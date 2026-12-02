package com.tournado.core.matches.integration;

import com.tournado.core.common.domain.Discipline;
import com.tournado.core.integrations.chess.ChessGameSyncClient;
import com.tournado.core.integrations.chess.ChessSyncOutcome;
import com.tournado.core.matches.api.dto.ChessSyncResponse;
import com.tournado.core.matches.service.ChessSyncService;
import com.tournado.core.support.IntegrationTestBase;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DisplayName("US-29: automatic Chess.com match result sync")
class ChessSyncIntegrationTest extends IntegrationTestBase {

    @MockBean
    private ChessGameSyncClient chessGameSyncClient;

    @Autowired
    private ChessSyncService chessSyncService;

    @Test
    @DisplayName("US-29 sc.1: finished Chess.com game imports score, saves chess_import_logs, closes match and advances")
    void givenFinishedChessComGame_syncChessMatch_shouldImportLogAndAdvanceWinner() throws Exception {
        UUID organizer = db.player("Organizer");
        UUID player1 = db.player("Alice");
        UUID player2 = db.player("Bob");
        jdbcTemplate.update("UPDATE users SET chess_username = 'alice_kma' WHERE id = ?", player1);
        jdbcTemplate.update("UPDATE users SET chess_username = 'bob_kpi' WHERE id = ?", player2);
        UUID team1 = db.team("Alice Team", Discipline.CHESS, player1);
        UUID team2 = db.team("Bob Team", Discipline.CHESS, player2);
        UUID tournamentId = db.tournament(organizer, Discipline.CHESS, 8, "IN_PROGRESS",
                Instant.now().minus(3, ChronoUnit.HOURS));
        UUID bracketId = db.bracket(tournamentId, 2);
        UUID semifinalId = db.match(tournamentId, bracketId, 1, 1, team1, team2, "IN_PROGRESS");
        UUID finalId = db.match(tournamentId, bracketId, 2, 1, null, null, "PENDING");
        when(chessGameSyncClient.findMatchResult(eq("alice_kma"), eq("bob_kpi"), any()))
                .thenReturn(ChessSyncOutcome.finishedWin(
                        "https://www.chess.com/game/live/99900011",
                        "alice_kma",
                        "bob_kpi",
                        new BigDecimal("1.0"),
                        new BigDecimal("0.0"),
                        "alice_kma"
                ));

        MvcResult result = mockMvc.perform(post("/api/v1/matches/{matchId}/chess/sync", semifinalId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(player1)))
                .andExpect(status().isOk())
                .andReturn();

        ChessSyncResponse actual = read(result, ChessSyncResponse.class);
        assertThat(actual).usingRecursiveComparison().isEqualTo(
                new ChessSyncResponse(
                        "https://www.chess.com/game/live/99900011",
                        new BigDecimal("1.0"),
                        new BigDecimal("0.0"),
                        team1,
                        "IMPORTED"
                )
        );
        Map<String, Object> matchRow = jdbcTemplate.queryForMap(
                "SELECT status, winner_team_id FROM matches WHERE id = ?", semifinalId);
        UUID finalTeam1 = jdbcTemplate.queryForObject(
                "SELECT team1_id FROM matches WHERE id = ?", UUID.class, finalId);
        Integer logsCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM chess_import_logs WHERE match_id = ?", Integer.class, semifinalId);
        assertThat(matchRow).containsEntry("status", "COMPLETED").containsEntry("winner_team_id", team1);
        assertThat(finalTeam1).isEqualTo(team1);
        assertThat(logsCount).isEqualTo(1);
    }

    @Test
    @DisplayName("US-29 AC3: scheduled draw sync opens a dispute resolvable by organizer via US-34")
    void givenDrawOnChessComDuringScheduledPoll_syncActiveChessMatches_shouldOpenDisputeResolvableByOrganizer() throws Exception {
        UUID organizer = db.player("Organizer");
        UUID player1 = db.player("Alice");
        UUID player2 = db.player("Bob");
        jdbcTemplate.update("UPDATE users SET chess_username = 'alice_kma' WHERE id = ?", player1);
        jdbcTemplate.update("UPDATE users SET chess_username = 'bob_kpi' WHERE id = ?", player2);
        UUID team1 = db.team("Alice Team", Discipline.CHESS, player1);
        UUID team2 = db.team("Bob Team", Discipline.CHESS, player2);
        UUID tournamentId = db.tournament(organizer, Discipline.CHESS, 8, "IN_PROGRESS",
                Instant.now().minus(3, ChronoUnit.HOURS));
        UUID bracketId = db.bracket(tournamentId, 1);
        UUID matchId = db.match(tournamentId, bracketId, 1, 1, team1, team2, "IN_PROGRESS");
        when(chessGameSyncClient.findMatchResult(eq("alice_kma"), eq("bob_kpi"), any()))
                .thenReturn(ChessSyncOutcome.draw(
                        "https://www.chess.com/game/live/77700011",
                        "alice_kma",
                        "bob_kpi"
                ));

        chessSyncService.syncActiveChessMatches();

        String matchStatus = jdbcTemplate.queryForObject(
                "SELECT status FROM matches WHERE id = ?", String.class, matchId);
        UUID disputeId = jdbcTemplate.queryForObject(
                "SELECT id FROM disputes WHERE match_id = ? AND status = 'OPEN'", UUID.class, matchId);
        assertThat(matchStatus).isEqualTo("DISPUTED");
        assertThat(disputeId).isNotNull();

        mockMvc.perform(post("/api/v1/disputes/{disputeId}/resolve", disputeId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(organizer))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"decision":"MANUAL_SCORE","team1Score":1,"team2Score":0,"notes":"Blitz tiebreak"}
                                """))
                .andExpect(status().isOk());

        Map<String, Object> resolvedMatch = jdbcTemplate.queryForMap(
                "SELECT status, winner_team_id FROM matches WHERE id = ?", matchId);
        assertThat(resolvedMatch).containsEntry("status", "COMPLETED").containsEntry("winner_team_id", team1);
    }
}

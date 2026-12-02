package com.tournado.core.matches.service;

import com.tournado.core.common.domain.Discipline;
import com.tournado.core.integrations.chess.ChessGameSyncClient;
import com.tournado.core.integrations.chess.ChessSyncOutcome;
import com.tournado.core.matches.api.dto.ChessSyncResponse;
import com.tournado.core.matches.domain.ChessImportLogEntity;
import com.tournado.core.matches.domain.MatchEntity;
import com.tournado.core.matches.domain.MatchStatus;
import com.tournado.core.matches.exception.ChessApiUnavailableException;
import com.tournado.core.matches.exception.MatchAccessDeniedException;
import com.tournado.core.matches.exception.ScoreEntryNotAvailableException;
import com.tournado.core.matches.repository.ChessImportLogRepository;
import com.tournado.core.matches.repository.MatchRepository;
import com.tournado.core.teams.service.TeamMemberView;
import com.tournado.core.teams.service.TeamQueryService;
import com.tournado.core.teams.service.TeamView;
import com.tournado.core.tournaments.service.TournamentParticipantsQueryService;
import com.tournado.core.tournaments.service.TournamentQueryService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static com.tournado.core.matches.MatchTestResources.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChessSyncServiceTest {

    @Mock
    private MatchRepository matchRepository;

    @Mock
    private ChessImportLogRepository chessImportLogRepository;

    @Mock
    private MatchResultService matchResultService;

    @Mock
    private ChessGameSyncClient chessGameSyncClient;

    @Mock
    private TeamQueryService teamQueryService;

    @Mock
    private TournamentQueryService tournamentQueryService;

    @Mock
    private TournamentParticipantsQueryService tournamentParticipantsQueryService;

    private ChessSyncService chessSyncService;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        chessSyncService = new ChessSyncService(
                matchRepository,
                chessImportLogRepository,
                matchResultService,
                chessGameSyncClient,
                teamQueryService,
                tournamentQueryService,
                tournamentParticipantsQueryService,
                fixedClock
        );
    }

    @Test
    void givenCompletedWinOnChessCom_syncMatch_shouldLogImportCompleteMatchAndReturnWinner() {
        MatchEntity match = buildInProgressChessMatch();
        Map<UUID, TeamView> teams = buildChessTeams();
        when(matchRepository.findByIdForUpdate(MATCH_ID)).thenReturn(Optional.of(match));
        when(tournamentQueryService.findTournamentById(CHESS_TOURNAMENT_ID))
                .thenReturn(Optional.of(buildChessTournamentResponse()));
        when(teamQueryService.findTeamsByIds(Set.of(TEAM1_ID, TEAM2_ID))).thenReturn(teams);
        when(chessImportLogRepository.findByMatchId(MATCH_ID)).thenReturn(Optional.empty());
        when(chessGameSyncClient.findMatchResult("alice_chess", "bob_chess", NOW))
                .thenReturn(ChessSyncOutcome.finishedWin(
                        "https://www.chess.com/game/live/12345678",
                        "alice_chess",
                        "bob_chess",
                        new BigDecimal("1.0"),
                        new BigDecimal("0.0"),
                        "alice_chess"
                ));

        ChessSyncResponse response = chessSyncService.syncMatch(MATCH_ID, CAPTAIN1_ID);

        ArgumentCaptor<ChessImportLogEntity> logCaptor = ArgumentCaptor.forClass(ChessImportLogEntity.class);
        verify(chessImportLogRepository).save(logCaptor.capture());
        assertThat(logCaptor.getValue().getMatchId()).isEqualTo(MATCH_ID);
        assertThat(logCaptor.getValue().getExternalGameUrl()).isEqualTo("https://www.chess.com/game/live/12345678");
        assertThat(logCaptor.getValue().getWhiteUsername()).isEqualTo("alice_chess");
        verify(matchResultService).completeMatch(MATCH_ID, TEAM1_ID);
        assertThat(response).usingRecursiveComparison().isEqualTo(
                new ChessSyncResponse(
                        "https://www.chess.com/game/live/12345678",
                        new BigDecimal("1.0"),
                        new BigDecimal("0.0"),
                        TEAM1_ID,
                        "IMPORTED"
                )
        );
    }

    @Test
    void givenGameNotPlayedYet_syncMatch_shouldKeepInProgressAndReturnPending() {
        MatchEntity match = buildInProgressChessMatch();
        when(matchRepository.findByIdForUpdate(MATCH_ID)).thenReturn(Optional.of(match));
        when(tournamentQueryService.findTournamentById(CHESS_TOURNAMENT_ID))
                .thenReturn(Optional.of(buildChessTournamentResponse()));
        when(teamQueryService.findTeamsByIds(Set.of(TEAM1_ID, TEAM2_ID))).thenReturn(buildChessTeams());
        when(chessImportLogRepository.findByMatchId(MATCH_ID)).thenReturn(Optional.empty());
        when(chessGameSyncClient.findMatchResult("alice_chess", "bob_chess", NOW))
                .thenReturn(ChessSyncOutcome.notFound());

        ChessSyncResponse response = chessSyncService.syncMatch(MATCH_ID, CAPTAIN1_ID);

        verifyNoInteractions(matchResultService);
        verify(chessImportLogRepository, never()).save(any());
        assertThat(response).usingRecursiveComparison().isEqualTo(
                new ChessSyncResponse(null, null, null, null, "PENDING_RESULT")
        );
    }

    @Test
    void givenDrawOnChessCom_syncMatch_shouldKeepInProgressAndNotAdvanceWinner() {
        MatchEntity match = buildInProgressChessMatch();
        when(matchRepository.findByIdForUpdate(MATCH_ID)).thenReturn(Optional.of(match));
        when(tournamentQueryService.findTournamentById(CHESS_TOURNAMENT_ID))
                .thenReturn(Optional.of(buildChessTournamentResponse()));
        when(teamQueryService.findTeamsByIds(Set.of(TEAM1_ID, TEAM2_ID))).thenReturn(buildChessTeams());
        when(chessImportLogRepository.findByMatchId(MATCH_ID)).thenReturn(Optional.empty());
        when(chessGameSyncClient.findMatchResult("alice_chess", "bob_chess", NOW))
                .thenReturn(ChessSyncOutcome.draw(
                        "https://www.chess.com/game/live/77777777",
                        "alice_chess",
                        "bob_chess"
                ));

        ChessSyncResponse response = chessSyncService.syncMatch(MATCH_ID, CAPTAIN1_ID);

        verifyNoInteractions(matchResultService);
        assertThat(response).usingRecursiveComparison().isEqualTo(
                new ChessSyncResponse(
                        "https://www.chess.com/game/live/77777777",
                        new BigDecimal("0.5"),
                        new BigDecimal("0.5"),
                        null,
                        "DRAW"
                )
        );
    }

    @Test
    void givenUnavailableChessComApi_syncMatch_shouldThrowChessApiUnavailableException() {
        MatchEntity match = buildInProgressChessMatch();
        when(matchRepository.findByIdForUpdate(MATCH_ID)).thenReturn(Optional.of(match));
        when(tournamentQueryService.findTournamentById(CHESS_TOURNAMENT_ID))
                .thenReturn(Optional.of(buildChessTournamentResponse()));
        when(teamQueryService.findTeamsByIds(Set.of(TEAM1_ID, TEAM2_ID))).thenReturn(buildChessTeams());
        when(chessImportLogRepository.findByMatchId(MATCH_ID)).thenReturn(Optional.empty());
        when(chessGameSyncClient.findMatchResult("alice_chess", "bob_chess", NOW))
                .thenReturn(ChessSyncOutcome.unavailable());

        assertThatThrownBy(() -> chessSyncService.syncMatch(MATCH_ID, CAPTAIN1_ID))
                .isInstanceOf(ChessApiUnavailableException.class);
        verifyNoInteractions(matchResultService);
    }

    @Test
    void givenNonParticipantNonOrganizer_syncMatch_shouldThrowMatchAccessDeniedException() {
        MatchEntity match = buildInProgressChessMatch();
        when(matchRepository.findByIdForUpdate(MATCH_ID)).thenReturn(Optional.of(match));
        when(teamQueryService.findTeamsByIds(Set.of(TEAM1_ID, TEAM2_ID))).thenReturn(buildChessTeams());
        when(tournamentParticipantsQueryService.findOrganizerId(CHESS_TOURNAMENT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> chessSyncService.syncMatch(MATCH_ID, OUTSIDER_USER_ID))
                .isInstanceOf(MatchAccessDeniedException.class);
        verifyNoInteractions(chessGameSyncClient, matchResultService);
    }

    @Test
    void givenCs2Match_syncMatch_shouldThrowScoreEntryNotAvailableException() {
        MatchEntity match = buildInProgressCs2MatchEntity();
        when(matchRepository.findByIdForUpdate(MATCH_ID)).thenReturn(Optional.of(match));
        when(teamQueryService.findTeamsByIds(Set.of(TEAM1_ID, TEAM2_ID))).thenReturn(buildTeamsById());
        when(tournamentQueryService.findTournamentById(CS2_TOURNAMENT_ID))
                .thenReturn(Optional.of(buildCs2TournamentResponse()));

        assertThatThrownBy(() -> chessSyncService.syncMatch(MATCH_ID, CAPTAIN1_ID))
                .isInstanceOf(ScoreEntryNotAvailableException.class);
        verifyNoInteractions(chessGameSyncClient, matchResultService);
    }

    @Test
    void givenScheduledPollWithUnavailableApi_syncActiveChessMatches_shouldSwallowFailureWithoutDisputing() {
        MatchEntity match = buildInProgressChessMatch();
        when(matchRepository.findByStatus(MatchStatus.IN_PROGRESS)).thenReturn(List.of(match));
        when(matchRepository.findByIdForUpdate(MATCH_ID)).thenReturn(Optional.of(match));
        when(tournamentQueryService.findTournamentById(CHESS_TOURNAMENT_ID))
                .thenReturn(Optional.of(buildChessTournamentResponse()));
        when(teamQueryService.findTeamsByIds(Set.of(TEAM1_ID, TEAM2_ID))).thenReturn(buildChessTeams());
        when(chessImportLogRepository.findByMatchId(MATCH_ID)).thenReturn(Optional.empty());
        when(chessGameSyncClient.findMatchResult("alice_chess", "bob_chess", NOW))
                .thenReturn(ChessSyncOutcome.unavailable());

        chessSyncService.syncActiveChessMatches();

        verifyNoInteractions(matchResultService);
    }

    private MatchEntity buildInProgressChessMatch() {
        MatchEntity match = buildPendingMatchEntity();
        match.setTournamentId(CHESS_TOURNAMENT_ID);
        match.setStatus(MatchStatus.IN_PROGRESS);
        match.setTeam1Ready(true);
        match.setTeam2Ready(true);
        return match;
    }

    private Map<UUID, TeamView> buildChessTeams() {
        return Map.of(
                TEAM1_ID,
                new TeamView(
                        TEAM1_ID,
                        TEAM1_NAME,
                        Discipline.CHESS,
                        CAPTAIN1_ID,
                        1,
                        1,
                        true,
                        List.of(new TeamMemberView(CAPTAIN1_ID, "Alice", true, null, null, "alice_chess"))
                ),
                TEAM2_ID,
                new TeamView(
                        TEAM2_ID,
                        TEAM2_NAME,
                        Discipline.CHESS,
                        CAPTAIN2_ID,
                        1,
                        1,
                        true,
                        List.of(new TeamMemberView(CAPTAIN2_ID, "Bob", true, null, null, "bob_chess"))
                )
        );
    }
}

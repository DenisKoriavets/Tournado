package com.tournado.core.bracket.integration;

import com.tournado.core.common.domain.Discipline;
import com.tournado.core.support.ApiError;
import com.tournado.core.support.IntegrationTestBase;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DisplayName("US-35 / US-36: standings CSV export and tournament completion guard")
class StandingsExportIntegrationTest extends IntegrationTestBase {

    @Test
    @DisplayName("US-36 sc.3: anonymous gets 401 and non-organizer gets 403 AUTH_FORBIDDEN")
    void givenNonOrganizerOrAnonymous_exportStandings_shouldReturn401Or403() throws Exception {
        UUID organizer = db.player("Organizer");
        UUID outsider = db.player("Outsider");
        UUID tournamentId = db.tournament(organizer, Discipline.CS2, 8, "COMPLETED",
                Instant.now().minus(5, ChronoUnit.HOURS));

        mockMvc.perform(get("/api/v1/tournaments/{id}/standings/export", tournamentId))
                .andExpect(status().isUnauthorized());

        MvcResult forbiddenResult = mockMvc.perform(get("/api/v1/tournaments/{id}/standings/export", tournamentId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(outsider)))
                .andExpect(status().isForbidden())
                .andReturn();

        assertThat(readError(forbiddenResult)).isEqualTo(new ApiError(403, "AUTH_FORBIDDEN"));
    }

    @Test
    @DisplayName("US-36 sc.2: exporting an in-progress tournament returns 409 TOURNAMENT_NOT_COMPLETED")
    void givenInProgressTournament_exportStandings_shouldReturn409Conflict() throws Exception {
        UUID organizer = db.player("Organizer");
        UUID tournamentId = db.tournament(organizer, Discipline.CS2, 8, "IN_PROGRESS",
                Instant.now().minus(2, ChronoUnit.HOURS));

        MvcResult result = mockMvc.perform(get("/api/v1/tournaments/{id}/standings/export", tournamentId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(organizer)))
                .andExpect(status().isConflict())
                .andReturn();

        assertThat(readError(result)).isEqualTo(new ApiError(409, "TOURNAMENT_NOT_COMPLETED"));
    }

    @Test
    @DisplayName("US-36 sc.1 / sc.4: completed tournament exports UTF-8 BOM CSV with Cyrillic teams and locked rosters")
    void givenCompletedTournament_exportStandings_shouldReturnOrderedCsvOmittingExcluded() throws Exception {
        UUID organizer = db.player("Organizer");
        UUID cap1 = db.player("КіберСокіл");
        UUID cap2 = db.player("ТитанГравець");
        UUID cap3 = db.player("ВовкГравець");
        UUID cap4 = db.player("ОрелГравець");
        UUID excludedCap = db.player("ExcludedCap");
        UUID team1 = db.team("Могилянка", Discipline.CS2, cap1);
        UUID team2 = db.team("КПІ Титани", Discipline.CS2, cap2);
        UUID team3 = db.team("Львівські Вовки", Discipline.CS2, cap3);
        UUID team4 = db.team("Харків Орли", Discipline.CS2, cap4);
        UUID excludedTeam = db.team("НеЯвились", Discipline.CS2, excludedCap);
        UUID tournamentId = db.tournament(organizer, Discipline.CS2, 8, "COMPLETED",
                Instant.now().minus(5, ChronoUnit.HOURS));
        db.registration(tournamentId, team1, "CHECKED_IN");
        db.registration(tournamentId, team2, "CHECKED_IN");
        db.registration(tournamentId, team3, "CHECKED_IN");
        db.registration(tournamentId, team4, "CHECKED_IN");
        db.registration(tournamentId, excludedTeam, "EXCLUDED");
        UUID bracketId = db.bracket(tournamentId, 2);
        UUID sf1 = db.match(tournamentId, bracketId, 1, 1, team1, team3, "COMPLETED");
        UUID sf2 = db.match(tournamentId, bracketId, 1, 2, team2, team4, "COMPLETED");
        UUID fin = db.match(tournamentId, bracketId, 2, 1, team1, team2, "COMPLETED");
        jdbcTemplate.update("UPDATE matches SET winner_team_id = ? WHERE id = ?", team1, sf1);
        jdbcTemplate.update("UPDATE matches SET winner_team_id = ? WHERE id = ?", team2, sf2);
        jdbcTemplate.update("UPDATE matches SET winner_team_id = ? WHERE id = ?", team1, fin);

        MvcResult result = mockMvc.perform(get("/api/v1/tournaments/{id}/standings/export", tournamentId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(organizer)))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/csv;charset=UTF-8"))
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"tournament-" + tournamentId + "-standings.csv\""))
                .andReturn();

        String body = new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        assertThat(body).startsWith("\uFEFFPlace,Team Name,Players\n");
        assertThat(body).doesNotContain("НеЯвились");
        assertThat(body.substring(1)).isEqualTo(
                "Place,Team Name,Players\n"
                        + "1,Могилянка,КіберСокіл\n"
                        + "2,КПІ Титани,ТитанГравець\n"
                        + "3,Львівські Вовки,ВовкГравець\n"
                        + "4,Харків Орли,ОрелГравець\n"
        );
    }
}

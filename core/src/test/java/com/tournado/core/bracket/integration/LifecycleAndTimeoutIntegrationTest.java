package com.tournado.core.bracket.integration;

import com.tournado.core.bracket.service.BracketLifecycleScheduler;
import com.tournado.core.common.domain.Discipline;
import com.tournado.core.matches.service.MatchTimeoutService;
import com.tournado.core.support.IntegrationTestBase;
import com.tournado.core.tournaments.api.dto.RegisteredTeamItem;
import com.tournado.core.tournaments.api.dto.TournamentRegistrationsResponse;
import com.tournado.core.tournaments.domain.RegistrationStatus;
import com.tournado.core.tournaments.service.TournamentBracketService;
import com.tournado.core.tournaments.service.TournamentCheckInLifecycleService;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DisplayName("US-15, US-17, US-18, US-24, US-25: lifecycle and match timeout integration")
class LifecycleAndTimeoutIntegrationTest extends IntegrationTestBase {

    @Autowired
    private TournamentCheckInLifecycleService checkInLifecycleService;

    @Autowired
    private BracketLifecycleScheduler bracketLifecycleScheduler;

    @Autowired
    private MatchTimeoutService matchTimeoutService;

    @Autowired
    private TournamentBracketService tournamentBracketService;

    @Test
    @DisplayName("US-15: openDueCheckIns activates check-in when check_in_opens_at has passed")
    void givenTournamentPastCheckInOpensAt_openDueCheckIns_shouldActivateCheckIn() {
        UUID organizer = db.player("Organizer");
        Instant pastCheckIn = Instant.now().minus(10, ChronoUnit.MINUTES);
        UUID tournamentId = db.tournament(organizer, Discipline.CS2, 8, "REGISTRATION_OPEN",
                pastCheckIn.minus(1, ChronoUnit.HOURS));
        jdbcTemplate.update("UPDATE tournaments SET check_in_opens_at = ?, start_time_at = ? WHERE id = ?",
                Timestamp.from(pastCheckIn),
                Timestamp.from(Instant.now().plus(20, ChronoUnit.MINUTES)),
                tournamentId);

        checkInLifecycleService.openDueCheckIns();

        String status = jdbcTemplate.queryForObject(
                "SELECT status FROM tournaments WHERE id = ?", String.class, tournamentId);
        assertThat(status).isEqualTo("CHECK_IN_ACTIVE");
    }

    @Test
    @DisplayName("US-17 / US-18: startDueTournaments excludes no-shows, locks rosters and builds bracket")
    void givenCheckedInAndNoShowTeamsAtStartTime_startDueTournaments_shouldExcludeNoShowsAndBuildBracket()
            throws Exception {
        UUID organizer = db.player("Organizer");
        UUID tournamentId = db.tournament(organizer, Discipline.CS2, 8, "CHECK_IN_ACTIVE",
                Instant.now().minus(3, ChronoUnit.HOURS));
        List<UUID> checkedInTeams = List.of(
                db.fullTeam("Team A", Discipline.CS2, db.player("Cap A")),
                db.fullTeam("Team B", Discipline.CS2, db.player("Cap B")),
                db.fullTeam("Team C", Discipline.CS2, db.player("Cap C")),
                db.fullTeam("Team D", Discipline.CS2, db.player("Cap D"))
        );
        checkedInTeams.forEach(teamId -> db.registration(tournamentId, teamId, "CHECKED_IN"));
        UUID noShowTeam = db.fullTeam("NoShow", Discipline.CS2, db.player("NoShow Cap"));
        db.registration(tournamentId, noShowTeam, "REGISTERED");

        bracketLifecycleScheduler.startDueTournaments();

        String tournamentStatus = jdbcTemplate.queryForObject(
                "SELECT status FROM tournaments WHERE id = ?", String.class, tournamentId);
        String noShowStatus = jdbcTemplate.queryForObject(
                "SELECT status FROM registrations WHERE tournament_id = ? AND team_id = ?",
                String.class, tournamentId, noShowTeam);
        Integer matchesCreated = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM matches WHERE tournament_id = ?", Integer.class, tournamentId);
        MvcResult regsResult = mockMvc.perform(get("/api/v1/tournaments/{id}/registrations", tournamentId))
                .andExpect(status().isOk())
                .andReturn();
        TournamentRegistrationsResponse regsResponse = read(regsResult, TournamentRegistrationsResponse.class);
        assertThat(tournamentStatus).isEqualTo("IN_PROGRESS");
        assertThat(noShowStatus).isEqualTo("EXCLUDED");
        assertThat(matchesCreated).isEqualTo(3);
        assertThat(regsResponse.registeredCount()).isEqualTo(4);
        assertThat(regsResponse.teams())
                .filteredOn(t -> t.teamId().equals(noShowTeam))
                .extracting(RegisteredTeamItem::status)
                .containsExactly(RegistrationStatus.EXCLUDED);
    }

    @Test
    @DisplayName("US-24: expired ready check awards FORFEIT victory to ready team and advances to next round")
    void givenExpiredReadyCheckWithOneReadyTeam_processExpiredReadyChecks_shouldSetForfeitAndAdvance() {
        UUID organizer = db.player("Organizer");
        UUID team1 = db.fullTeam("Ready Squad", Discipline.CS2, db.player("Cap 1"));
        UUID team2 = db.fullTeam("Absent Squad", Discipline.CS2, db.player("Cap 2"));
        UUID tournamentId = db.tournament(organizer, Discipline.CS2, 8, "IN_PROGRESS",
                Instant.now().minus(3, ChronoUnit.HOURS));
        UUID bracketId = db.bracket(tournamentId, 2);
        UUID semifinalId = db.match(tournamentId, bracketId, 1, 1, team1, team2, "READY_CHECK");
        UUID finalId = db.match(tournamentId, bracketId, 2, 1, null, null, "PENDING");
        jdbcTemplate.update(
                "UPDATE matches SET team1_ready = TRUE, team2_ready = FALSE, ready_deadline_at = ? WHERE id = ?",
                Timestamp.from(Instant.now().minus(1, ChronoUnit.MINUTES)), semifinalId);

        matchTimeoutService.processExpiredReadyChecks();

        Map<String, Object> semifinal = jdbcTemplate.queryForMap(
                "SELECT status, winner_team_id FROM matches WHERE id = ?", semifinalId);
        UUID finalTeam1 = jdbcTemplate.queryForObject(
                "SELECT team1_id FROM matches WHERE id = ?", UUID.class, finalId);
        assertThat(semifinal).containsEntry("status", "FORFEIT").containsEntry("winner_team_id", team1);
        assertThat(finalTeam1).isEqualTo(team1);
    }

    @Test
    @DisplayName("US-25: expired pick/ban turn automatically bans one remaining map and flips turn")
    void givenExpiredBanTurn_processExpiredBanTurns_shouldInsertBanAndAdvanceTurn() {
        UUID organizer = db.player("Organizer");
        UUID team1 = db.fullTeam("Team 1", Discipline.CS2, db.player("Cap 1"));
        UUID team2 = db.fullTeam("Team 2", Discipline.CS2, db.player("Cap 2"));
        UUID tournamentId = db.tournament(organizer, Discipline.CS2, 8, "IN_PROGRESS",
                Instant.now().minus(3, ChronoUnit.HOURS));
        jdbcTemplate.update(
                "INSERT INTO tournament_map_pool (id, tournament_id, map_name, sort_order) VALUES "
                        + "(uuid_generate_v4(), ?, 'de_mirage', 0), "
                        + "(uuid_generate_v4(), ?, 'de_inferno', 1), "
                        + "(uuid_generate_v4(), ?, 'de_nuke', 2)",
                tournamentId, tournamentId, tournamentId);
        UUID bracketId = db.bracket(tournamentId, 1);
        UUID matchId = db.match(tournamentId, bracketId, 1, 1, team1, team2, "PICK_BAN");
        jdbcTemplate.update(
                "UPDATE matches SET current_ban_turn_team_id = ?, ban_deadline_at = ? WHERE id = ?",
                team1, Timestamp.from(Instant.now().minus(10, ChronoUnit.SECONDS)), matchId);

        matchTimeoutService.processExpiredBanTurns();

        Integer banCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM match_bans WHERE match_id = ?", Integer.class, matchId);
        UUID nextTurnTeam = jdbcTemplate.queryForObject(
                "SELECT current_ban_turn_team_id FROM matches WHERE id = ?", UUID.class, matchId);
        assertThat(banCount).isEqualTo(1);
        assertThat(nextTurnTeam).isEqualTo(team2);
    }

    @Test
    @DisplayName("US-17: under-populated tournament marks auto_start_attempted_at once and is not re-polled")
    void givenInsufficientCheckedInTeamsAtStartTime_startDueTournaments_shouldNotRePollEveryTick() {
        UUID organizer = db.player("Organizer");
        UUID team1 = db.fullTeam("Solo Team", Discipline.CS2, db.player("Cap 1"));
        UUID tournamentId = db.tournament(organizer, Discipline.CS2, 8, "CHECK_IN_ACTIVE",
                Instant.now().minus(3, ChronoUnit.HOURS));
        db.registration(tournamentId, team1, "CHECKED_IN");

        bracketLifecycleScheduler.startDueTournaments();

        Timestamp attemptedAt = jdbcTemplate.queryForObject(
                "SELECT auto_start_attempted_at FROM tournaments WHERE id = ?", Timestamp.class, tournamentId);
        List<UUID> dueAgain = tournamentBracketService.findTournamentIdsDueForStart(Instant.now().plusSeconds(60));
        assertThat(attemptedAt).isNotNull();
        assertThat(dueAgain).doesNotContain(tournamentId);
    }

    @Test
    @DisplayName("US-24 / US-35: double forfeit in Final completes the tournament without leaving IN_PROGRESS deadlock")
    void givenExpiredReadyCheckInFinalWithNoReadyTeams_processExpiredReadyChecks_shouldCompleteTournament() {
        UUID organizer = db.player("Organizer");
        UUID team1 = db.fullTeam("Alpha", Discipline.CS2, db.player("Cap 1"));
        UUID team2 = db.fullTeam("Beta", Discipline.CS2, db.player("Cap 2"));
        UUID tournamentId = db.tournament(organizer, Discipline.CS2, 8, "IN_PROGRESS",
                Instant.now().minus(3, ChronoUnit.HOURS));
        UUID bracketId = db.bracket(tournamentId, 1);
        UUID finalId = db.match(tournamentId, bracketId, 1, 1, team1, team2, "READY_CHECK");
        jdbcTemplate.update(
                "UPDATE matches SET team1_ready = FALSE, team2_ready = FALSE, ready_deadline_at = ? WHERE id = ?",
                Timestamp.from(Instant.now().minus(1, ChronoUnit.MINUTES)), finalId);

        matchTimeoutService.processExpiredReadyChecks();

        String matchStatus = jdbcTemplate.queryForObject("SELECT status FROM matches WHERE id = ?", String.class, finalId);
        String tournamentStatus = jdbcTemplate.queryForObject(
                "SELECT status FROM tournaments WHERE id = ?", String.class, tournamentId);
        assertThat(matchStatus).isEqualTo("FORFEIT");
        assertThat(tournamentStatus).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("US-14: registration deadline freezes roster snapshots even before check-in or start time")
    void givenTournamentPastRegistrationDeadline_lockDueTournamentRosters_shouldFreezeRosterSnapshots() {
        UUID organizer = db.player("Organizer");
        UUID captain = db.player("FrozenCap");
        UUID teamId = db.fullTeam("Frozen Squad", Discipline.CS2, captain);
        Instant pastDeadline = Instant.now().minus(5, ChronoUnit.MINUTES);
        UUID tournamentId = db.tournament(organizer, Discipline.CS2, 8, "REGISTRATION_OPEN", pastDeadline);
        db.registration(tournamentId, teamId, "REGISTERED");

        checkInLifecycleService.lockDueTournamentRosters();
        jdbcTemplate.update("UPDATE users SET display_name = 'RenamedLater' WHERE id = ?", captain);

        List<String> frozenNames = jdbcTemplate.queryForList(
                "SELECT s.display_name FROM registration_roster_snapshots s "
                        + "JOIN registrations r ON s.registration_id = r.id "
                        + "WHERE r.tournament_id = ? AND s.is_captain = TRUE",
                String.class,
                tournamentId
        );
        assertThat(frozenNames).containsExactly("FrozenCap");
    }

    @Test
    @DisplayName("US-17 / US-18: tournament with 2 checked-in teams starts and generates single Final match")
    void givenTwoCheckedInTeamsAtStartTime_startDueTournaments_shouldGenerateSingleFinalMatch() {
        UUID organizer = db.player("Organizer");
        UUID tournamentId = db.tournament(organizer, Discipline.CS2, 8, "CHECK_IN_ACTIVE",
                Instant.now().minus(3, ChronoUnit.HOURS));
        UUID team1 = db.fullTeam("Duo Alpha", Discipline.CS2, db.player("Cap 1"));
        UUID team2 = db.fullTeam("Duo Beta", Discipline.CS2, db.player("Cap 2"));
        db.registration(tournamentId, team1, "CHECKED_IN");
        db.registration(tournamentId, team2, "CHECKED_IN");

        bracketLifecycleScheduler.startDueTournaments();

        String tournamentStatus = jdbcTemplate.queryForObject(
                "SELECT status FROM tournaments WHERE id = ?", String.class, tournamentId);
        Integer matchesCreated = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM matches WHERE tournament_id = ?", Integer.class, tournamentId);
        String finalStatus = jdbcTemplate.queryForObject(
                "SELECT status FROM matches WHERE tournament_id = ? AND round_number = 1 AND match_order = 1",
                String.class, tournamentId);
        assertThat(tournamentStatus).isEqualTo("IN_PROGRESS");
        assertThat(matchesCreated).isEqualTo(1);
        assertThat(finalStatus).isEqualTo("READY_CHECK");
    }

    @Test
    @DisplayName("US-24: early-round double forfeit grants BYE win to sibling winner and completes tournament")
    void givenEarlyRoundDoubleForfeitAndSiblingWinner_processExpiredReadyChecks_shouldAutoAdvanceSiblingByBye() {
        UUID organizer = db.player("Organizer");
        UUID team1 = db.fullTeam("Alpha", Discipline.CS2, db.player("Cap 1"));
        UUID team2 = db.fullTeam("Beta", Discipline.CS2, db.player("Cap 2"));
        UUID team3 = db.fullTeam("Gamma", Discipline.CS2, db.player("Cap 3"));
        UUID team4 = db.fullTeam("Delta", Discipline.CS2, db.player("Cap 4"));
        UUID tournamentId = db.tournament(organizer, Discipline.CS2, 8, "IN_PROGRESS",
                Instant.now().minus(3, ChronoUnit.HOURS));
        UUID bracketId = db.bracket(tournamentId, 2);
        UUID sf1 = db.match(tournamentId, bracketId, 1, 1, team1, team4, "COMPLETED");
        jdbcTemplate.update("UPDATE matches SET winner_team_id = ? WHERE id = ?", team1, sf1);
        UUID sf2 = db.match(tournamentId, bracketId, 1, 2, team2, team3, "READY_CHECK");
        jdbcTemplate.update(
                "UPDATE matches SET team1_ready = FALSE, team2_ready = FALSE, ready_deadline_at = ? WHERE id = ?",
                Timestamp.from(Instant.now().minus(1, ChronoUnit.MINUTES)), sf2);
        UUID finalId = db.match(tournamentId, bracketId, 2, 1, team1, null, "PENDING");

        matchTimeoutService.processExpiredReadyChecks();

        Map<String, Object> finalMatch = jdbcTemplate.queryForMap(
                "SELECT status, is_bye, winner_team_id FROM matches WHERE id = ?", finalId);
        String tournamentStatus = jdbcTemplate.queryForObject(
                "SELECT status FROM tournaments WHERE id = ?", String.class, tournamentId);
        assertThat(finalMatch)
                .containsEntry("status", "COMPLETED")
                .containsEntry("is_bye", true)
                .containsEntry("winner_team_id", team1);
        assertThat(tournamentStatus).isEqualTo("COMPLETED");
    }
}

package com.tournado.core.bracket.service;

import com.tournado.core.bracket.domain.BracketEntity;
import com.tournado.core.bracket.exception.TournamentNotCompletedException;
import com.tournado.core.bracket.repository.BracketRepository;
import com.tournado.core.common.domain.Discipline;
import com.tournado.core.matches.domain.MatchStatus;
import com.tournado.core.matches.service.BracketMatchView;
import com.tournado.core.matches.service.MatchBracketService;
import com.tournado.core.teams.service.TeamQueryService;
import com.tournado.core.teams.service.TeamView;
import com.tournado.core.tournaments.api.dto.TournamentResponse;
import com.tournado.core.tournaments.exception.OnlyOrganizerAllowedException;
import com.tournado.core.tournaments.service.RosterEntryView;
import com.tournado.core.tournaments.service.TournamentParticipantsQueryService;
import com.tournado.core.tournaments.service.TournamentQueryService;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static com.tournado.core.bracket.BracketTestResources.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StandingsCsvExportServiceTest {

    @Mock
    private TournamentQueryService tournamentQueryService;

    @Mock
    private TournamentParticipantsQueryService tournamentParticipantsQueryService;

    @Mock
    private BracketRepository bracketRepository;

    @Mock
    private MatchBracketService matchBracketService;

    @Mock
    private TeamQueryService teamQueryService;

    private StandingsCsvExportService exportService;

    @BeforeEach
    void setUp() {
        exportService = new StandingsCsvExportService(
                tournamentQueryService,
                tournamentParticipantsQueryService,
                bracketRepository,
                matchBracketService,
                teamQueryService
        );
    }

    @Test
    void givenNonOrganizer_exportStandingsCsv_shouldThrowOnlyOrganizerAllowedException() {
        when(tournamentQueryService.findTournamentById(TOURNAMENT_ID))
                .thenReturn(Optional.of(buildCompletedTournamentResponse()));
        when(tournamentParticipantsQueryService.findOrganizerId(TOURNAMENT_ID))
                .thenReturn(Optional.of(ORGANIZER_USER_ID));

        assertThatThrownBy(() -> exportService.exportStandingsCsv(TOURNAMENT_ID, OTHER_USER_ID))
                .isInstanceOf(OnlyOrganizerAllowedException.class);
        verifyNoInteractions(bracketRepository, matchBracketService);
    }

    @Test
    void givenInProgressTournament_exportStandingsCsv_shouldThrowTournamentNotCompletedException() {
        when(tournamentQueryService.findTournamentById(TOURNAMENT_ID))
                .thenReturn(Optional.of(buildInProgressTournamentResponse()));
        when(tournamentParticipantsQueryService.findOrganizerId(TOURNAMENT_ID))
                .thenReturn(Optional.of(ORGANIZER_USER_ID));

        assertThatThrownBy(() -> exportService.exportStandingsCsv(TOURNAMENT_ID, ORGANIZER_USER_ID))
                .isInstanceOf(TournamentNotCompletedException.class);
        verifyNoInteractions(bracketRepository, matchBracketService);
    }

    @Test
    void givenCompletedTournamentWithCyrillicTeams_exportStandingsCsv_shouldSortByPlaceAndIncludeUtf8Bom() {
        BracketEntity bracket = new BracketEntity();
        bracket.setId(BRACKET_ID);
        bracket.setTournamentId(TOURNAMENT_ID);
        bracket.setTotalRounds(2);
        List<BracketMatchView> matches = List.of(
                new BracketMatchView(MATCH_R1_1_ID, 1, 1, TEAM_1_ID, TEAM_2_ID, TEAM_1_ID, MatchStatus.COMPLETED, false),
                new BracketMatchView(MATCH_R1_2_ID, 1, 2, TEAM_3_ID, TEAM_4_ID, TEAM_3_ID, MatchStatus.COMPLETED, false),
                new BracketMatchView(MATCH_R2_1_ID, 2, 1, TEAM_1_ID, TEAM_3_ID, TEAM_1_ID, MatchStatus.COMPLETED, false)
        );
        Map<UUID, TeamView> teams = Map.of(
                TEAM_1_ID, new TeamView(TEAM_1_ID, "Могилянка, \"Київ\"", Discipline.CS2, ORGANIZER_USER_ID, 1, 5, true, List.of()),
                TEAM_2_ID, new TeamView(TEAM_2_ID, "Соколи", Discipline.CS2, OTHER_USER_ID, 1, 5, true, List.of()),
                TEAM_3_ID, new TeamView(TEAM_3_ID, "Титани", Discipline.CS2, OTHER_USER_ID, 1, 5, true, List.of()),
                TEAM_4_ID, new TeamView(TEAM_4_ID, "Вовки", Discipline.CS2, OTHER_USER_ID, 1, 5, true, List.of())
        );
        when(tournamentQueryService.findTournamentById(TOURNAMENT_ID))
                .thenReturn(Optional.of(buildCompletedTournamentResponse()));
        when(tournamentParticipantsQueryService.findOrganizerId(TOURNAMENT_ID))
                .thenReturn(Optional.of(ORGANIZER_USER_ID));
        when(bracketRepository.findByTournamentId(TOURNAMENT_ID)).thenReturn(Optional.of(bracket));
        when(matchBracketService.findMatchesByTournamentId(TOURNAMENT_ID)).thenReturn(matches);
        when(teamQueryService.findTeamsByIds(Set.of(TEAM_1_ID, TEAM_2_ID, TEAM_3_ID, TEAM_4_ID))).thenReturn(teams);
        when(tournamentParticipantsQueryService.findLockedRostersByTournamentId(TOURNAMENT_ID)).thenReturn(Map.of(
                TEAM_1_ID, List.of(new RosterEntryView(UUID.randomUUID(), "Гравець1", "id1", true)),
                TEAM_3_ID, List.of(new RosterEntryView(UUID.randomUUID(), "Титан1", "id3", true)),
                TEAM_2_ID, List.of(new RosterEntryView(UUID.randomUUID(), "Сокіл1", "id2", true)),
                TEAM_4_ID, List.of(new RosterEntryView(UUID.randomUUID(), "Вовк1", "id4", true))
        ));

        byte[] csvBytes = exportService.exportStandingsCsv(TOURNAMENT_ID, ORGANIZER_USER_ID);
        String csv = new String(csvBytes, StandardCharsets.UTF_8);

        assertThat(csv).startsWith("\uFEFFPlace,Team Name,Players\n");
        assertThat(csv.substring(1)).isEqualTo(
                "Place,Team Name,Players\n"
                        + "1,\"Могилянка, \"\"Київ\"\"\",Гравець1\n"
                        + "2,Титани,Титан1\n"
                        + "3,Соколи,Сокіл1\n"
                        + "4,Вовки,Вовк1\n"
        );
    }

    @Test
    void givenFormulaInjectionCharactersInTeamAndPlayerNames_exportStandingsCsv_shouldNeutralizeFormulas() {
        BracketEntity bracket = new BracketEntity();
        bracket.setId(BRACKET_ID);
        bracket.setTournamentId(TOURNAMENT_ID);
        bracket.setTotalRounds(1);
        List<BracketMatchView> matches = List.of(
                new BracketMatchView(MATCH_R1_1_ID, 1, 1, TEAM_1_ID, TEAM_2_ID, TEAM_1_ID, MatchStatus.COMPLETED, false)
        );
        Map<UUID, TeamView> teams = Map.of(
                TEAM_1_ID, new TeamView(TEAM_1_ID, "=CMD|' /C calc'!A0", Discipline.CS2, ORGANIZER_USER_ID, 1, 5, true, List.of()),
                TEAM_2_ID, new TeamView(TEAM_2_ID, "+SUM(1,2)", Discipline.CS2, OTHER_USER_ID, 1, 5, true, List.of())
        );
        when(tournamentQueryService.findTournamentById(TOURNAMENT_ID))
                .thenReturn(Optional.of(buildCompletedTournamentResponse()));
        when(tournamentParticipantsQueryService.findOrganizerId(TOURNAMENT_ID))
                .thenReturn(Optional.of(ORGANIZER_USER_ID));
        when(bracketRepository.findByTournamentId(TOURNAMENT_ID)).thenReturn(Optional.of(bracket));
        when(matchBracketService.findMatchesByTournamentId(TOURNAMENT_ID)).thenReturn(matches);
        when(teamQueryService.findTeamsByIds(Set.of(TEAM_1_ID, TEAM_2_ID))).thenReturn(teams);
        when(tournamentParticipantsQueryService.findLockedRostersByTournamentId(TOURNAMENT_ID)).thenReturn(Map.of(
                TEAM_1_ID, List.of(new RosterEntryView(UUID.randomUUID(), "@evil_player", "id1", true)),
                TEAM_2_ID, List.of(new RosterEntryView(UUID.randomUUID(), "-dash_player", "id2", true))
        ));

        String csv = new String(exportService.exportStandingsCsv(TOURNAMENT_ID, ORGANIZER_USER_ID), StandardCharsets.UTF_8);

        assertThat(csv.substring(1)).isEqualTo(
                "Place,Team Name,Players\n"
                        + "1,'=CMD|' /C calc'!A0,'@evil_player\n"
                        + "2,\"'+SUM(1,2)\",'-dash_player\n"
        );
    }
}

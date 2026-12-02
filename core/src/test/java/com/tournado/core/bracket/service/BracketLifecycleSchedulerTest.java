package com.tournado.core.bracket.service;

import com.tournado.core.bracket.exception.BracketAlreadyGeneratedException;
import com.tournado.core.bracket.exception.InsufficientTeamsForBracketException;
import com.tournado.core.tournaments.service.TournamentBracketService;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static com.tournado.core.tournaments.TournamentTestResources.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BracketLifecycleSchedulerTest {

    @Mock
    private TournamentBracketService tournamentBracketService;

    @Mock
    private BracketService bracketService;

    private BracketLifecycleScheduler scheduler;

    @BeforeEach
    void setUp() {
        Clock startClock = Clock.fixed(START_TIME, ZoneOffset.UTC);
        scheduler = new BracketLifecycleScheduler(tournamentBracketService, bracketService, startClock);
    }

    @Test
    void givenDueTournament_startDueTournaments_shouldInvokeAutoBracketGeneration() {
        when(tournamentBracketService.findTournamentIdsDueForStart(START_TIME)).thenReturn(List.of(TOURNAMENT_ID));

        scheduler.startDueTournaments();

        verify(bracketService).generateBracketAutomatically(TOURNAMENT_ID);
    }

    @Test
    void givenTournamentWithInsufficientTeams_startDueTournaments_shouldContinueWithoutThrowing() {
        UUID secondTournamentId = UUID.randomUUID();
        when(tournamentBracketService.findTournamentIdsDueForStart(START_TIME))
                .thenReturn(List.of(TOURNAMENT_ID, secondTournamentId));
        doThrow(new InsufficientTeamsForBracketException(1))
                .when(bracketService).generateBracketAutomatically(TOURNAMENT_ID);

        scheduler.startDueTournaments();

        verify(bracketService).generateBracketAutomatically(secondTournamentId);
    }

    @Test
    void givenBracketAlreadyGeneratedConcurrently_startDueTournaments_shouldIgnoreAndContinue() {
        when(tournamentBracketService.findTournamentIdsDueForStart(START_TIME)).thenReturn(List.of(TOURNAMENT_ID));
        doThrow(new BracketAlreadyGeneratedException(TOURNAMENT_ID))
                .when(bracketService).generateBracketAutomatically(TOURNAMENT_ID);

        assertThatCode(() -> scheduler.startDueTournaments()).doesNotThrowAnyException();
    }
}

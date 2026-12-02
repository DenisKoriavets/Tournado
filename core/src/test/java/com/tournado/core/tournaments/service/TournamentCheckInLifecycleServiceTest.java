package com.tournado.core.tournaments.service;

import com.tournado.core.common.domain.Discipline;
import com.tournado.core.tournaments.domain.RegistrationStatus;
import com.tournado.core.tournaments.domain.TournamentEntity;
import com.tournado.core.tournaments.domain.TournamentStatus;
import com.tournado.core.tournaments.repository.TournamentRepository;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static com.tournado.core.tournaments.TournamentTestResources.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TournamentCheckInLifecycleServiceTest {

    @Mock
    private TournamentRepository tournamentRepository;

    @Mock
    private RegistrationService registrationService;

    private TournamentCheckInLifecycleService service;

    @BeforeEach
    void setUp() {
        Clock checkInTimeClock = Clock.fixed(CHECK_IN_OPENS, ZoneOffset.UTC);
        service = new TournamentCheckInLifecycleService(tournamentRepository, registrationService, checkInTimeClock);
    }

    @Test
    void givenTournamentAtCheckInOpensAt_openDueCheckIns_shouldTransitionToCheckInActive() {
        TournamentEntity tournament = buildTournamentEntity(TOURNAMENT_ID, Discipline.CS2, 16);
        tournament.setStatus(TournamentStatus.REGISTRATION_OPEN);
        when(tournamentRepository.findByStatusAndCheckInOpensAtLessThanEqualAndStartTimeAtGreaterThan(
                TournamentStatus.REGISTRATION_OPEN, CHECK_IN_OPENS, CHECK_IN_OPENS))
                .thenReturn(List.of(tournament));
        when(tournamentRepository.findByIdForUpdate(TOURNAMENT_ID)).thenReturn(Optional.of(tournament));

        service.openDueCheckIns();

        ArgumentCaptor<TournamentEntity> captor = ArgumentCaptor.forClass(TournamentEntity.class);
        verify(tournamentRepository).save(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(TournamentStatus.CHECK_IN_ACTIVE);
    }

    @Test
    void givenTournamentAlreadyMovedToInProgress_openDueCheckIns_shouldSkipUpdate() {
        TournamentEntity stale = buildTournamentEntity(TOURNAMENT_ID, Discipline.CS2, 16);
        TournamentEntity current = buildTournamentEntity(TOURNAMENT_ID, Discipline.CS2, 16);
        current.setStatus(TournamentStatus.IN_PROGRESS);
        when(tournamentRepository.findByStatusAndCheckInOpensAtLessThanEqualAndStartTimeAtGreaterThan(
                TournamentStatus.REGISTRATION_OPEN, CHECK_IN_OPENS, CHECK_IN_OPENS))
                .thenReturn(List.of(stale));
        when(tournamentRepository.findByIdForUpdate(TOURNAMENT_ID)).thenReturn(Optional.of(current));

        service.openDueCheckIns();

        verify(tournamentRepository, never()).save(any());
    }

    @Test
    void givenTournamentPastRegistrationDeadline_lockDueTournamentRosters_shouldFreezeSnapshots() {
        when(tournamentRepository.findTournamentIdsNeedingRosterFreeze(
                List.of(TournamentStatus.REGISTRATION_OPEN, TournamentStatus.CHECK_IN_ACTIVE),
                List.of(RegistrationStatus.REGISTERED, RegistrationStatus.CHECKED_IN),
                CHECK_IN_OPENS))
                .thenReturn(List.of(TOURNAMENT_ID));

        service.lockDueTournamentRosters();

        verify(registrationService).lockRostersForTournament(TOURNAMENT_ID);
    }

    @Test
    void givenOneTournamentFailsFreeze_lockDueTournamentRosters_shouldContinueRemainingTournaments() {
        UUID secondTournamentId = UUID.randomUUID();
        when(tournamentRepository.findTournamentIdsNeedingRosterFreeze(
                List.of(TournamentStatus.REGISTRATION_OPEN, TournamentStatus.CHECK_IN_ACTIVE),
                List.of(RegistrationStatus.REGISTERED, RegistrationStatus.CHECKED_IN),
                CHECK_IN_OPENS))
                .thenReturn(List.of(TOURNAMENT_ID, secondTournamentId));
        doThrow(new IllegalStateException("broken roster"))
                .when(registrationService)
                .lockRostersForTournament(TOURNAMENT_ID);

        service.lockDueTournamentRosters();

        verify(registrationService).lockRostersForTournament(secondTournamentId);
    }
}

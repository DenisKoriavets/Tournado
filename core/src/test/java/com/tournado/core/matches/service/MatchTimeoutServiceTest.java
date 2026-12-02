package com.tournado.core.matches.service;

import com.tournado.core.matches.domain.MatchEntity;
import com.tournado.core.matches.domain.MatchStatus;
import com.tournado.core.matches.repository.MatchRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import static com.tournado.core.matches.MatchTestResources.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MatchTimeoutServiceTest {

    @Mock
    private MatchRepository matchRepository;

    @Mock
    private MatchResultService matchResultService;

    @Mock
    private MatchFlowService matchFlowService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private MatchTimeoutService service;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        service = new MatchTimeoutService(matchRepository, matchResultService, matchFlowService, eventPublisher, fixedClock);
    }

    @Test
    void givenExpiredReadyCheckWithOnlyTeam1Ready_processExpiredReadyChecks_shouldForfeitMatchToTeam1() {
        MatchEntity match = buildReadyCheckMatchEntityWithTeam1Ready();
        match.setReadyDeadlineAt(NOW.minusSeconds(5L));
        when(matchRepository.findByStatusAndReadyDeadlineAtBefore(MatchStatus.READY_CHECK, NOW))
                .thenReturn(List.of(match));
        when(matchRepository.findByIdForUpdate(MATCH_ID)).thenReturn(Optional.of(match));

        service.processExpiredReadyChecks();

        verify(matchResultService).forfeitMatch(MATCH_ID, TEAM1_ID);
    }

    @Test
    void givenExpiredReadyCheckWithOnlyTeam2Ready_processExpiredReadyChecks_shouldForfeitMatchToTeam2() {
        MatchEntity match = buildPendingMatchEntity();
        match.setStatus(MatchStatus.READY_CHECK);
        match.setTeam1Ready(false);
        match.setTeam2Ready(true);
        match.setReadyDeadlineAt(NOW.minusSeconds(1L));
        when(matchRepository.findByStatusAndReadyDeadlineAtBefore(MatchStatus.READY_CHECK, NOW))
                .thenReturn(List.of(match));
        when(matchRepository.findByIdForUpdate(MATCH_ID)).thenReturn(Optional.of(match));

        service.processExpiredReadyChecks();

        verify(matchResultService).forfeitMatch(MATCH_ID, TEAM2_ID);
    }

    @Test
    void givenExpiredReadyCheckWithNeitherTeamReady_processExpiredReadyChecks_shouldForfeitMatchWithNoWinner() {
        MatchEntity match = buildPendingMatchEntity();
        match.setStatus(MatchStatus.READY_CHECK);
        match.setReadyDeadlineAt(NOW.minusSeconds(1L));
        when(matchRepository.findByStatusAndReadyDeadlineAtBefore(MatchStatus.READY_CHECK, NOW))
                .thenReturn(List.of(match));
        when(matchRepository.findByIdForUpdate(MATCH_ID)).thenReturn(Optional.of(match));

        service.processExpiredReadyChecks();

        ArgumentCaptor<MatchEntity> captor = ArgumentCaptor.forClass(MatchEntity.class);
        verify(matchRepository).save(captor.capture());
        assertThat(captor.getValue())
                .usingRecursiveComparison()
                .isEqualTo(buildExpectedForfeitMatchWithoutWinner());
        verifyNoInteractions(matchResultService);
    }

    @Test
    void givenBothReadyBeforeTimeoutHandled_processExpiredReadyChecks_shouldDoNothing() {
        MatchEntity match = buildPickBanMatchEntity(TEAM1_ID);
        when(matchRepository.findByStatusAndReadyDeadlineAtBefore(MatchStatus.READY_CHECK, NOW))
                .thenReturn(List.of(match));
        when(matchRepository.findByIdForUpdate(MATCH_ID)).thenReturn(Optional.of(match));

        service.processExpiredReadyChecks();

        verifyNoInteractions(matchResultService);
        verify(matchRepository, never()).save(any());
    }

    @Test
    void givenExpiredPickBanTurn_processExpiredBanTurns_shouldTriggerAutoBan() {
        MatchEntity match = buildPickBanMatchEntity(TEAM1_ID);
        match.setBanDeadlineAt(Instant.from(NOW).minusSeconds(1L));
        when(matchRepository.findByStatusAndBanDeadlineAtBefore(MatchStatus.PICK_BAN, NOW))
                .thenReturn(List.of(match));

        service.processExpiredBanTurns();

        verify(matchFlowService).autoBanRandomRemainingMap(MATCH_ID);
    }
}

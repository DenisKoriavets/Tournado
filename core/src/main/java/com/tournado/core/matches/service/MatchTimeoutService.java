package com.tournado.core.matches.service;

import com.tournado.core.matches.domain.MatchEntity;
import com.tournado.core.matches.domain.MatchStatus;
import com.tournado.core.matches.repository.MatchRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * US-24 / US-25: enforces server-side Ready Check (10 min) and Map Ban (30 sec) deadlines.
 */
@Service
public class MatchTimeoutService {

    private final MatchRepository matchRepository;
    private final MatchResultService matchResultService;
    private final MatchFlowService matchFlowService;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    public MatchTimeoutService(
            MatchRepository matchRepository,
            MatchResultService matchResultService,
            MatchFlowService matchFlowService,
            ApplicationEventPublisher eventPublisher,
            Clock clock) {
        this.matchRepository = matchRepository;
        this.matchResultService = matchResultService;
        this.matchFlowService = matchFlowService;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
    }

    @Transactional
    public void processExpiredReadyChecks() {
        Instant now = Instant.now(clock);
        List<MatchEntity> expiredMatches = matchRepository.findByStatusAndReadyDeadlineAtBefore(MatchStatus.READY_CHECK, now);
        for (MatchEntity candidate : expiredMatches) {
            matchRepository.findByIdForUpdate(candidate.getId()).ifPresent(match -> applyReadyTimeout(match, now));
        }
    }

    @Transactional
    public void processExpiredBanTurns() {
        Instant now = Instant.now(clock);
        List<MatchEntity> expiredMatches = matchRepository.findByStatusAndBanDeadlineAtBefore(MatchStatus.PICK_BAN, now);
        for (MatchEntity candidate : expiredMatches) {
            matchFlowService.autoBanRandomRemainingMap(candidate.getId());
        }
    }

    private void applyReadyTimeout(MatchEntity match, Instant now) {
        if (match.getStatus() != MatchStatus.READY_CHECK
                || match.getReadyDeadlineAt() == null
                || !now.isAfter(match.getReadyDeadlineAt())) {
            return;
        }
        if (match.isTeam1Ready() && match.isTeam2Ready()) {
            return;
        }
        UUID winnerTeamId = null;
        if (match.isTeam1Ready() && !match.isTeam2Ready()) {
            winnerTeamId = match.getTeam1Id();
        } else if (match.isTeam2Ready() && !match.isTeam1Ready()) {
            winnerTeamId = match.getTeam2Id();
        }
        if (winnerTeamId != null) {
            matchResultService.forfeitMatch(match.getId(), winnerTeamId);
            return;
        }
        match.setStatus(MatchStatus.FORFEIT);
        match.setWinnerTeamId(null);
        matchRepository.save(match);
        eventPublisher.publishEvent(new MatchRoomUpdatedEvent(match.getId()));
        eventPublisher.publishEvent(new MatchCompletedEvent(match.getId(), match.getTournamentId(), null, false));
    }
}

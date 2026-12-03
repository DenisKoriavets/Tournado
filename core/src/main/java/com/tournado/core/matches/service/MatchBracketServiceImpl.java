package com.tournado.core.matches.service;

import com.tournado.core.matches.domain.MatchEntity;
import com.tournado.core.matches.domain.MatchStatus;
import com.tournado.core.matches.repository.MatchRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MatchBracketServiceImpl implements MatchBracketService {

    private final MatchRepository matchRepository;
    private final Clock clock;
    private final ApplicationEventPublisher eventPublisher;

    public MatchBracketServiceImpl(MatchRepository matchRepository, Clock clock) {
        this(matchRepository, clock, event -> {
        });
    }

    @Autowired
    public MatchBracketServiceImpl(
            MatchRepository matchRepository,
            Clock clock,
            ApplicationEventPublisher eventPublisher) {
        this.matchRepository = matchRepository;
        this.clock = clock;
        this.eventPublisher = eventPublisher;
    }

    @Override
    @Transactional
    public void createBracketMatches(List<BracketMatchSeed> seeds) {
        Instant now = Instant.now(clock);
        List<MatchEntity> entities = seeds.stream()
                .map(seed -> toEntity(seed, now))
                .toList();
        matchRepository.saveAll(entities);
    }

    @Override
    @Transactional(readOnly = true)
    public List<BracketMatchView> findMatchesByTournamentId(UUID tournamentId) {
        return matchRepository.findByTournamentIdOrderByRoundNumberAscMatchOrderAsc(tournamentId).stream()
                .map(this::toBracketMatchView)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<BracketMatchView> findMatchById(UUID matchId) {
        return matchRepository.findById(matchId)
                .map(this::toBracketMatchView);
    }

    @Override
    @Transactional
    public void advanceTeamToSlot(
            UUID tournamentId,
            int targetRoundNumber,
            int targetMatchOrder,
            boolean isTeam1Slot,
            UUID advancingTeamId,
            Instant readyDeadlineAt) {
        MatchEntity targetMatch = matchRepository
                .findByTournamentIdAndRoundNumberAndMatchOrder(tournamentId, targetRoundNumber, targetMatchOrder)
                .orElseThrow(() -> new IllegalStateException(
                        "Target bracket match not found: tournament=" + tournamentId
                                + ", round=" + targetRoundNumber + ", order=" + targetMatchOrder
                ));

        if (isTeam1Slot) {
            targetMatch.setTeam1Id(advancingTeamId);
        } else {
            targetMatch.setTeam2Id(advancingTeamId);
        }

        if (targetMatch.getTeam1Id() != null
                && targetMatch.getTeam2Id() != null
                && targetMatch.getStatus() == MatchStatus.PENDING) {
            targetMatch.setStatus(MatchStatus.READY_CHECK);
            targetMatch.setReadyDeadlineAt(readyDeadlineAt);
        }

        matchRepository.save(targetMatch);
    }

    @Override
    @Transactional
    public void completeMatchAsBye(
            UUID tournamentId,
            int targetRoundNumber,
            int targetMatchOrder,
            UUID winnerTeamId) {
        MatchEntity targetMatch = findRequiredBracketMatch(tournamentId, targetRoundNumber, targetMatchOrder);
        if (targetMatch.getStatus() == MatchStatus.COMPLETED || targetMatch.getStatus() == MatchStatus.FORFEIT) {
            return;
        }
        Instant now = Instant.now(clock);
        targetMatch.setWinnerTeamId(winnerTeamId);
        targetMatch.setStatus(MatchStatus.COMPLETED);
        targetMatch.setBye(true);
        targetMatch.setReadyDeadlineAt(null);
        targetMatch.setUpdatedAt(now);
        matchRepository.save(targetMatch);
        eventPublisher.publishEvent(new MatchRoomUpdatedEvent(targetMatch.getId()));
    }

    @Override
    @Transactional
    public void closeMatchAsDoubleForfeit(
            UUID tournamentId,
            int targetRoundNumber,
            int targetMatchOrder) {
        MatchEntity targetMatch = findRequiredBracketMatch(tournamentId, targetRoundNumber, targetMatchOrder);
        if (targetMatch.getStatus() == MatchStatus.COMPLETED || targetMatch.getStatus() == MatchStatus.FORFEIT) {
            return;
        }
        Instant now = Instant.now(clock);
        targetMatch.setWinnerTeamId(null);
        targetMatch.setStatus(MatchStatus.FORFEIT);
        targetMatch.setBye(false);
        targetMatch.setReadyDeadlineAt(null);
        targetMatch.setUpdatedAt(now);
        matchRepository.save(targetMatch);
        eventPublisher.publishEvent(new MatchRoomUpdatedEvent(targetMatch.getId()));
    }

    private MatchEntity findRequiredBracketMatch(UUID tournamentId, int roundNumber, int matchOrder) {
        return matchRepository
                .findByTournamentIdAndRoundNumberAndMatchOrder(tournamentId, roundNumber, matchOrder)
                .orElseThrow(() -> new IllegalStateException(
                        "Target bracket match not found: tournament=" + tournamentId
                                + ", round=" + roundNumber + ", order=" + matchOrder
                ));
    }

    private BracketMatchView toBracketMatchView(MatchEntity entity) {
        return new BracketMatchView(
                entity.getId(),
                entity.getRoundNumber(),
                entity.getMatchOrder(),
                entity.getTeam1Id(),
                entity.getTeam2Id(),
                entity.getWinnerTeamId(),
                entity.getStatus(),
                entity.isBye(),
                entity.getTeam1Score(),
                entity.getTeam2Score()
        );
    }

    private MatchEntity toEntity(BracketMatchSeed seed, Instant now) {
        MatchEntity entity = new MatchEntity();
        entity.setId(seed.matchId() != null ? seed.matchId() : UUID.randomUUID());
        entity.setTournamentId(seed.tournamentId());
        entity.setBracketId(seed.bracketId());
        entity.setRoundNumber(seed.roundNumber());
        entity.setMatchOrder(seed.matchOrder());
        entity.setTeam1Id(seed.team1Id());
        entity.setTeam2Id(seed.team2Id());
        entity.setWinnerTeamId(seed.winnerTeamId());
        entity.setStatus(seed.status());
        entity.setBye(seed.isBye());
        entity.setReadyDeadlineAt(seed.readyDeadlineAt());
        entity.setTeam1Ready(false);
        entity.setTeam2Ready(false);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        entity.setVersion(0L);
        return entity;
    }
}

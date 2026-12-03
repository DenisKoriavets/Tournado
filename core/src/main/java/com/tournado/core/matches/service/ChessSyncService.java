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
import com.tournado.core.matches.exception.MatchNotFoundException;
import com.tournado.core.matches.exception.MatchNotInProgressException;
import com.tournado.core.matches.exception.ScoreEntryNotAvailableException;
import com.tournado.core.matches.repository.ChessImportLogRepository;
import com.tournado.core.matches.repository.MatchRepository;
import com.tournado.core.teams.service.TeamMemberView;
import com.tournado.core.teams.service.TeamQueryService;
import com.tournado.core.teams.service.TeamView;
import com.tournado.core.tournaments.api.dto.TournamentResponse;
import com.tournado.core.tournaments.service.TournamentParticipantsQueryService;
import com.tournado.core.tournaments.service.TournamentQueryService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * US-29: imports finished Chess.com game results automatically and via manual sync.
 * External HTTP calls run outside database locks; writes commit in isolated REQUIRES_NEW transactions.
 */
@Service
public class ChessSyncService {

    private static final Logger LOG = LoggerFactory.getLogger(ChessSyncService.class);
    private static final BigDecimal HALF_POINT = new BigDecimal("0.5");

    private final MatchRepository matchRepository;
    private final ChessImportLogRepository chessImportLogRepository;
    private final MatchResultService matchResultService;
    private final ChessGameSyncClient chessGameSyncClient;
    private final TeamQueryService teamQueryService;
    private final TournamentQueryService tournamentQueryService;
    private final TournamentParticipantsQueryService tournamentParticipantsQueryService;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionOperations writeTransaction;
    private final Clock clock;
    private final Set<UUID> unavailableAlertedMatchIds = ConcurrentHashMap.newKeySet();

    public ChessSyncService(
            MatchRepository matchRepository,
            ChessImportLogRepository chessImportLogRepository,
            MatchResultService matchResultService,
            ChessGameSyncClient chessGameSyncClient,
            TeamQueryService teamQueryService,
            TournamentQueryService tournamentQueryService,
            TournamentParticipantsQueryService tournamentParticipantsQueryService,
            Clock clock) {
        this(
                matchRepository,
                chessImportLogRepository,
                matchResultService,
                chessGameSyncClient,
                teamQueryService,
                tournamentQueryService,
                tournamentParticipantsQueryService,
                event -> {
                },
                TransactionOperations.withoutTransaction(),
                clock
        );
    }

    public ChessSyncService(
            MatchRepository matchRepository,
            ChessImportLogRepository chessImportLogRepository,
            MatchResultService matchResultService,
            ChessGameSyncClient chessGameSyncClient,
            TeamQueryService teamQueryService,
            TournamentQueryService tournamentQueryService,
            TournamentParticipantsQueryService tournamentParticipantsQueryService,
            ApplicationEventPublisher eventPublisher,
            Clock clock) {
        this(
                matchRepository,
                chessImportLogRepository,
                matchResultService,
                chessGameSyncClient,
                teamQueryService,
                tournamentQueryService,
                tournamentParticipantsQueryService,
                eventPublisher,
                TransactionOperations.withoutTransaction(),
                clock
        );
    }

    public ChessSyncService(
            MatchRepository matchRepository,
            ChessImportLogRepository chessImportLogRepository,
            MatchResultService matchResultService,
            ChessGameSyncClient chessGameSyncClient,
            TeamQueryService teamQueryService,
            TournamentQueryService tournamentQueryService,
            TournamentParticipantsQueryService tournamentParticipantsQueryService,
            PlatformTransactionManager transactionManager,
            Clock clock) {
        this(
                matchRepository,
                chessImportLogRepository,
                matchResultService,
                chessGameSyncClient,
                teamQueryService,
                tournamentQueryService,
                tournamentParticipantsQueryService,
                event -> {
                },
                buildRequiresNewTemplate(transactionManager),
                clock
        );
    }

    @Autowired
    public ChessSyncService(
            MatchRepository matchRepository,
            ChessImportLogRepository chessImportLogRepository,
            MatchResultService matchResultService,
            ChessGameSyncClient chessGameSyncClient,
            TeamQueryService teamQueryService,
            TournamentQueryService tournamentQueryService,
            TournamentParticipantsQueryService tournamentParticipantsQueryService,
            ApplicationEventPublisher eventPublisher,
            PlatformTransactionManager transactionManager,
            Clock clock) {
        this(
                matchRepository,
                chessImportLogRepository,
                matchResultService,
                chessGameSyncClient,
                teamQueryService,
                tournamentQueryService,
                tournamentParticipantsQueryService,
                eventPublisher,
                buildRequiresNewTemplate(transactionManager),
                clock
        );
    }

    private ChessSyncService(
            MatchRepository matchRepository,
            ChessImportLogRepository chessImportLogRepository,
            MatchResultService matchResultService,
            ChessGameSyncClient chessGameSyncClient,
            TeamQueryService teamQueryService,
            TournamentQueryService tournamentQueryService,
            TournamentParticipantsQueryService tournamentParticipantsQueryService,
            ApplicationEventPublisher eventPublisher,
            TransactionOperations writeTransaction,
            Clock clock) {
        this.matchRepository = matchRepository;
        this.chessImportLogRepository = chessImportLogRepository;
        this.matchResultService = matchResultService;
        this.chessGameSyncClient = chessGameSyncClient;
        this.teamQueryService = teamQueryService;
        this.tournamentQueryService = tournamentQueryService;
        this.tournamentParticipantsQueryService = tournamentParticipantsQueryService;
        this.eventPublisher = eventPublisher;
        this.writeTransaction = writeTransaction;
        this.clock = clock;
    }

    private static TransactionOperations buildRequiresNewTemplate(PlatformTransactionManager transactionManager) {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return template;
    }

    public ChessSyncResponse syncMatch(UUID matchId, UUID requestingUserId) {
        MatchEntity match = matchRepository.findById(matchId)
                .orElseThrow(() -> new MatchNotFoundException(matchId));
        Map<UUID, TeamView> teamsById = loadTeamsForMatch(match);
        if (!isParticipant(teamsById, match, requestingUserId) && !isOrganizer(match.getTournamentId(), requestingUserId)) {
            throw new MatchAccessDeniedException();
        }
        TournamentResponse tournament = tournamentQueryService.findTournamentById(match.getTournamentId())
                .orElseThrow(() -> new IllegalStateException(
                        "Match references tournament '" + match.getTournamentId() + "' which no longer exists."));
        return performSync(match, tournament, teamsById, true, false);
    }

    public void syncActiveChessMatches() {
        List<MatchEntity> activeMatches = matchRepository.findByStatus(MatchStatus.IN_PROGRESS);
        Map<UUID, TournamentResponse> tournamentsCache = new HashMap<>();
        for (MatchEntity candidate : activeMatches) {
            try {
                TournamentResponse tournament = tournamentsCache.computeIfAbsent(
                        candidate.getTournamentId(),
                        id -> tournamentQueryService.findTournamentById(id).orElse(null)
                );
                if (tournament == null || tournament.discipline() != Discipline.CHESS) {
                    continue;
                }
                if (chessImportLogRepository.findByMatchId(candidate.getId()).isPresent()) {
                    continue;
                }
                Map<UUID, TeamView> teamsById = loadTeamsForMatch(candidate);
                performSync(candidate, tournament, teamsById, false, true);
            } catch (RuntimeException ex) {
                LOG.warn("Scheduled Chess.com sync failed for match {}", candidate.getId(), ex);
            }
        }
    }

    private ChessSyncResponse performSync(
            MatchEntity match,
            TournamentResponse tournament,
            Map<UUID, TeamView> teamsById,
            boolean throwOnUnavailable,
            boolean autoDisputeOnDraw) {
        if (tournament.discipline() != Discipline.CHESS) {
            throw new ScoreEntryNotAvailableException(
                    "Chess.com automatic sync is only available for Chess.com matches.");
        }
        if (match.getStatus() != MatchStatus.IN_PROGRESS) {
            throw new MatchNotInProgressException(
                    "Chess sync requires an in-progress match (current status: " + match.getStatus() + ").");
        }

        Optional<ChessImportLogEntity> existingLog = chessImportLogRepository.findByMatchId(match.getId());
        if (existingLog.isPresent()) {
            return responseFromExistingLog(match, existingLog.get());
        }

        String team1ChessUser = extractChessUsername(findTeam(teamsById, match.getTeam1Id()));
        String team2ChessUser = extractChessUsername(findTeam(teamsById, match.getTeam2Id()));
        Instant matchStartedAt = match.getUpdatedAt() != null ? match.getUpdatedAt() : match.getCreatedAt();
        ChessSyncOutcome outcome = chessGameSyncClient.findMatchResult(team1ChessUser, team2ChessUser, matchStartedAt);
        if (outcome.status() != ChessSyncOutcome.Status.UNAVAILABLE) {
            unavailableAlertedMatchIds.remove(match.getId());
        }

        return switch (outcome.status()) {
            case UNAVAILABLE -> {
                if (throwOnUnavailable) {
                    throw new ChessApiUnavailableException();
                }
                if (unavailableAlertedMatchIds.add(match.getId())) {
                    eventPublisher.publishEvent(new ChessSyncUnavailableEvent(match.getTournamentId(), match.getId()));
                }
                yield new ChessSyncResponse(null, null, null, null, "UNAVAILABLE");
            }
            case NOT_FOUND -> new ChessSyncResponse(null, null, null, null, "PENDING_RESULT");
            case DRAW -> handleDrawOutcome(match.getId(), teamsById, outcome, autoDisputeOnDraw);
            case FINISHED_WIN -> completeImportedWin(match.getId(), team1ChessUser, team2ChessUser, outcome);
        };
    }

    private ChessSyncResponse responseFromExistingLog(MatchEntity match, ChessImportLogEntity log) {
        if (HALF_POINT.compareTo(log.getWhiteScore()) == 0
                && HALF_POINT.compareTo(log.getBlackScore()) == 0
                && match.getWinnerTeamId() == null) {
            return new ChessSyncResponse(
                    log.getExternalGameUrl(), log.getWhiteScore(), log.getBlackScore(), null, "DRAW");
        }
        return new ChessSyncResponse(
                log.getExternalGameUrl(), log.getWhiteScore(), log.getBlackScore(), match.getWinnerTeamId(), "IMPORTED");
    }

    private ChessSyncResponse handleDrawOutcome(
            UUID matchId,
            Map<UUID, TeamView> teamsById,
            ChessSyncOutcome outcome,
            boolean autoDisputeOnDraw) {
        if (!autoDisputeOnDraw) {
            return new ChessSyncResponse(
                    outcome.externalGameUrl(), outcome.whiteScore(), outcome.blackScore(), null, "DRAW");
        }
        return writeTransaction.execute(status -> {
            MatchEntity lockedMatch = matchRepository.findByIdForUpdate(matchId)
                    .orElseThrow(() -> new MatchNotFoundException(matchId));
            Optional<ChessImportLogEntity> existingLog = chessImportLogRepository.findByMatchId(matchId);
            if (existingLog.isPresent()) {
                return responseFromExistingLog(lockedMatch, existingLog.get());
            }
            if (lockedMatch.getStatus() != MatchStatus.IN_PROGRESS) {
                return new ChessSyncResponse(
                        outcome.externalGameUrl(), outcome.whiteScore(), outcome.blackScore(), null, "DRAW");
            }
            saveImportLog(matchId, outcome);
            matchResultService.markDisputed(matchId);
            UUID initiatorTeamId = lockedMatch.getTeam1Id();
            TeamView initiatorTeam = findTeam(teamsById, initiatorTeamId);
            if (initiatorTeam != null && initiatorTeam.captainId() != null) {
                eventPublisher.publishEvent(new ChessDrawDetectedEvent(
                        matchId,
                        lockedMatch.getTournamentId(),
                        initiatorTeamId,
                        initiatorTeam.captainId(),
                        outcome.externalGameUrl()
                ));
            }
            return new ChessSyncResponse(
                    outcome.externalGameUrl(), outcome.whiteScore(), outcome.blackScore(), null, "DRAW");
        });
    }

    private ChessSyncResponse completeImportedWin(
            UUID matchId,
            String team1ChessUser,
            String team2ChessUser,
            ChessSyncOutcome outcome) {
        return writeTransaction.execute(status -> {
            MatchEntity lockedMatch = matchRepository.findByIdForUpdate(matchId)
                    .orElseThrow(() -> new MatchNotFoundException(matchId));
            Optional<ChessImportLogEntity> existingLog = chessImportLogRepository.findByMatchId(matchId);
            if (existingLog.isPresent()) {
                return responseFromExistingLog(lockedMatch, existingLog.get());
            }
            if (lockedMatch.getStatus() != MatchStatus.IN_PROGRESS) {
                throw new MatchNotInProgressException(
                        "Chess sync requires an in-progress match (current status: " + lockedMatch.getStatus() + ").");
            }

            UUID winnerTeamId;
            if (outcome.winnerUsername() != null && outcome.winnerUsername().equalsIgnoreCase(team1ChessUser)) {
                winnerTeamId = lockedMatch.getTeam1Id();
            } else if (outcome.winnerUsername() != null && outcome.winnerUsername().equalsIgnoreCase(team2ChessUser)) {
                winnerTeamId = lockedMatch.getTeam2Id();
            } else {
                return new ChessSyncResponse(null, null, null, null, "PENDING_RESULT");
            }

            saveImportLog(matchId, outcome);
            boolean team1Won = winnerTeamId.equals(lockedMatch.getTeam1Id());
            matchResultService.completeMatch(matchId, winnerTeamId, team1Won ? 1 : 0, team1Won ? 0 : 1);

            return new ChessSyncResponse(
                    outcome.externalGameUrl(), outcome.whiteScore(), outcome.blackScore(), winnerTeamId, "IMPORTED");
        });
    }

    private void saveImportLog(UUID matchId, ChessSyncOutcome outcome) {
        ChessImportLogEntity log = new ChessImportLogEntity();
        log.setId(UUID.randomUUID());
        log.setMatchId(matchId);
        log.setExternalGameUrl(outcome.externalGameUrl());
        log.setWhiteUsername(outcome.whiteUsername());
        log.setBlackUsername(outcome.blackUsername());
        log.setWhiteScore(outcome.whiteScore());
        log.setBlackScore(outcome.blackScore());
        log.setImportedAt(Instant.now(clock));
        chessImportLogRepository.save(log);
    }

    private Map<UUID, TeamView> loadTeamsForMatch(MatchEntity match) {
        Set<UUID> teamIds = Stream.of(match.getTeam1Id(), match.getTeam2Id())
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        return teamIds.isEmpty() ? Map.of() : teamQueryService.findTeamsByIds(teamIds);
    }

    private String extractChessUsername(TeamView team) {
        if (team == null || team.members() == null || team.members().isEmpty()) {
            return null;
        }
        return team.members().stream()
                .map(TeamMemberView::chessUsername)
                .filter(name -> name != null && !name.isBlank())
                .findFirst()
                .orElse(null);
    }

    private TeamView findTeam(Map<UUID, TeamView> teamsById, UUID teamId) {
        return teamId == null ? null : teamsById.get(teamId);
    }

    private boolean isParticipant(Map<UUID, TeamView> teamsById, MatchEntity match, UUID userId) {
        return userId != null && (isMember(findTeam(teamsById, match.getTeam1Id()), userId)
                || isMember(findTeam(teamsById, match.getTeam2Id()), userId));
    }

    private boolean isMember(TeamView team, UUID userId) {
        return team != null && team.members().stream().anyMatch(member -> member.userId().equals(userId));
    }

    private boolean isOrganizer(UUID tournamentId, UUID userId) {
        return userId != null && tournamentParticipantsQueryService.findOrganizerId(tournamentId)
                .map(userId::equals)
                .orElse(false);
    }
}

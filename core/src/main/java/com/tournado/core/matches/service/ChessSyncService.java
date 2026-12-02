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
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * US-29: imports finished Chess.com game results automatically and via manual sync.
 */
@Service
public class ChessSyncService {

    private static final Logger LOG = LoggerFactory.getLogger(ChessSyncService.class);

    private final MatchRepository matchRepository;
    private final ChessImportLogRepository chessImportLogRepository;
    private final MatchResultService matchResultService;
    private final ChessGameSyncClient chessGameSyncClient;
    private final TeamQueryService teamQueryService;
    private final TournamentQueryService tournamentQueryService;
    private final TournamentParticipantsQueryService tournamentParticipantsQueryService;
    private final Clock clock;

    public ChessSyncService(
            MatchRepository matchRepository,
            ChessImportLogRepository chessImportLogRepository,
            MatchResultService matchResultService,
            ChessGameSyncClient chessGameSyncClient,
            TeamQueryService teamQueryService,
            TournamentQueryService tournamentQueryService,
            TournamentParticipantsQueryService tournamentParticipantsQueryService,
            Clock clock) {
        this.matchRepository = matchRepository;
        this.chessImportLogRepository = chessImportLogRepository;
        this.matchResultService = matchResultService;
        this.chessGameSyncClient = chessGameSyncClient;
        this.teamQueryService = teamQueryService;
        this.tournamentQueryService = tournamentQueryService;
        this.tournamentParticipantsQueryService = tournamentParticipantsQueryService;
        this.clock = clock;
    }

    @Transactional
    public ChessSyncResponse syncMatch(UUID matchId, UUID requestingUserId) {
        MatchEntity match = matchRepository.findByIdForUpdate(matchId)
                .orElseThrow(() -> new MatchNotFoundException(matchId));
        Map<UUID, TeamView> teamsById = teamQueryService.findTeamsByIds(Set.of(match.getTeam1Id(), match.getTeam2Id()));
        if (!isParticipant(teamsById, match, requestingUserId) && !isOrganizer(match.getTournamentId(), requestingUserId)) {
            throw new MatchAccessDeniedException();
        }
        return performSync(match, teamsById, true);
    }

    @Transactional
    public void syncActiveChessMatches() {
        List<MatchEntity> activeMatches = matchRepository.findByStatus(MatchStatus.IN_PROGRESS);
        for (MatchEntity candidate : activeMatches) {
            try {
                Optional<MatchEntity> lockedOpt = matchRepository.findByIdForUpdate(candidate.getId());
                if (lockedOpt.isEmpty()) {
                    continue;
                }
                MatchEntity match = lockedOpt.get();
                TournamentResponse tournament = tournamentQueryService.findTournamentById(match.getTournamentId()).orElse(null);
                if (tournament == null || tournament.discipline() != Discipline.CHESS) {
                    continue;
                }
                Map<UUID, TeamView> teamsById = teamQueryService.findTeamsByIds(Set.of(match.getTeam1Id(), match.getTeam2Id()));
                performSync(match, teamsById, false);
            } catch (RuntimeException ex) {
                LOG.warn("Scheduled Chess.com sync failed for match {}", candidate.getId(), ex);
            }
        }
    }

    private ChessSyncResponse performSync(MatchEntity match, Map<UUID, TeamView> teamsById, boolean throwOnUnavailable) {
        TournamentResponse tournament = tournamentQueryService.findTournamentById(match.getTournamentId())
                .orElseThrow(() -> new IllegalStateException(
                        "Match references tournament '" + match.getTournamentId() + "' which no longer exists."));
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
            ChessImportLogEntity log = existingLog.get();
            return new ChessSyncResponse(
                    log.getExternalGameUrl(), log.getWhiteScore(), log.getBlackScore(), match.getWinnerTeamId(), "IMPORTED");
        }

        String team1ChessUser = extractChessUsername(teamsById.get(match.getTeam1Id()));
        String team2ChessUser = extractChessUsername(teamsById.get(match.getTeam2Id()));
        ChessSyncOutcome outcome = chessGameSyncClient.findMatchResult(team1ChessUser, team2ChessUser, match.getCreatedAt());

        return switch (outcome.status()) {
            case UNAVAILABLE -> {
                if (throwOnUnavailable) {
                    throw new ChessApiUnavailableException();
                }
                yield new ChessSyncResponse(null, null, null, null, "UNAVAILABLE");
            }
            case NOT_FOUND -> new ChessSyncResponse(null, null, null, null, "PENDING_RESULT");
            case DRAW -> new ChessSyncResponse(
                    outcome.externalGameUrl(), outcome.whiteScore(), outcome.blackScore(), null, "DRAW");
            case FINISHED_WIN -> completeImportedWin(match, team1ChessUser, team2ChessUser, outcome);
        };
    }

    private ChessSyncResponse completeImportedWin(
            MatchEntity match,
            String team1ChessUser,
            String team2ChessUser,
            ChessSyncOutcome outcome) {
        UUID winnerTeamId;
        if (outcome.winnerUsername() != null && outcome.winnerUsername().equalsIgnoreCase(team1ChessUser)) {
            winnerTeamId = match.getTeam1Id();
        } else if (outcome.winnerUsername() != null && outcome.winnerUsername().equalsIgnoreCase(team2ChessUser)) {
            winnerTeamId = match.getTeam2Id();
        } else {
            return new ChessSyncResponse(null, null, null, null, "PENDING_RESULT");
        }

        ChessImportLogEntity log = new ChessImportLogEntity();
        log.setId(UUID.randomUUID());
        log.setMatchId(match.getId());
        log.setExternalGameUrl(outcome.externalGameUrl());
        log.setWhiteUsername(outcome.whiteUsername());
        log.setBlackUsername(outcome.blackUsername());
        log.setWhiteScore(outcome.whiteScore());
        log.setBlackScore(outcome.blackScore());
        log.setImportedAt(Instant.now(clock));
        chessImportLogRepository.save(log);

        matchResultService.completeMatch(match.getId(), winnerTeamId);

        return new ChessSyncResponse(
                outcome.externalGameUrl(), outcome.whiteScore(), outcome.blackScore(), winnerTeamId, "IMPORTED");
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

    private boolean isParticipant(Map<UUID, TeamView> teamsById, MatchEntity match, UUID userId) {
        return isMember(teamsById.get(match.getTeam1Id()), userId) || isMember(teamsById.get(match.getTeam2Id()), userId);
    }

    private boolean isMember(TeamView team, UUID userId) {
        return team != null && team.members().stream().anyMatch(member -> member.userId().equals(userId));
    }

    private boolean isOrganizer(UUID tournamentId, UUID userId) {
        return tournamentParticipantsQueryService.findOrganizerId(tournamentId)
                .map(userId::equals)
                .orElse(false);
    }
}

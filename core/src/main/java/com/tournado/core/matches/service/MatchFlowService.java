package com.tournado.core.matches.service;

import com.tournado.core.common.domain.Discipline;
import com.tournado.core.matches.api.dto.BannedMapResponse;
import com.tournado.core.matches.api.dto.MatchCredentialsResponse;
import com.tournado.core.matches.api.dto.MatchRoomResponse;
import com.tournado.core.matches.api.dto.MatchTeamStateResponse;
import com.tournado.core.matches.api.dto.ReadyResponse;
import com.tournado.core.matches.domain.MatchBanEntity;
import com.tournado.core.matches.domain.MatchCredentialsEntity;
import com.tournado.core.matches.domain.MatchEntity;
import com.tournado.core.matches.domain.MatchStatus;
import com.tournado.core.matches.exception.BanPhaseCompletedException;
import com.tournado.core.matches.exception.BanTurnExpiredException;
import com.tournado.core.matches.exception.MapAlreadyBannedException;
import com.tournado.core.matches.exception.MatchAccessDeniedException;
import com.tournado.core.matches.exception.MatchNotFoundException;
import com.tournado.core.matches.exception.MatchNotInProgressException;
import com.tournado.core.matches.exception.NotYourBanTurnException;
import com.tournado.core.matches.exception.ReadyCheckClosedException;
import com.tournado.core.matches.repository.MatchBanRepository;
import com.tournado.core.matches.repository.MatchCredentialsRepository;
import com.tournado.core.matches.repository.MatchRepository;
import com.tournado.core.matches.repository.ScoreSubmissionRepository;
import com.tournado.core.teams.exception.OnlyCaptainAllowedException;
import com.tournado.core.teams.service.TeamQueryService;
import com.tournado.core.teams.service.TeamView;
import com.tournado.core.tournaments.api.dto.TournamentResponse;
import com.tournado.core.tournaments.service.TournamentParticipantsQueryService;
import com.tournado.core.tournaments.service.TournamentQueryService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MatchFlowService {

    private static final Duration READY_CHECK_WINDOW = Duration.ofMinutes(10);
    private static final Duration BAN_TURN_WINDOW = Duration.ofSeconds(30);
    private static final String ROOM_CODE_ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
    private static final int ROOM_CODE_LENGTH = 6;
    private static final String FALLBACK_CS2_CONNECT = "connect 127.0.0.1:27015";

    private final MatchRepository matchRepository;
    private final MatchBanRepository matchBanRepository;
    private final MatchCredentialsRepository matchCredentialsRepository;
    private final ScoreSubmissionRepository scoreSubmissionRepository;
    private final TeamQueryService teamQueryService;
    private final TournamentQueryService tournamentQueryService;
    private final TournamentParticipantsQueryService tournamentParticipantsQueryService;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    public MatchFlowService(
            MatchRepository matchRepository,
            MatchBanRepository matchBanRepository,
            MatchCredentialsRepository matchCredentialsRepository,
            ScoreSubmissionRepository scoreSubmissionRepository,
            TeamQueryService teamQueryService,
            TournamentQueryService tournamentQueryService,
            TournamentParticipantsQueryService tournamentParticipantsQueryService,
            ApplicationEventPublisher eventPublisher,
            Clock clock) {
        this.matchRepository = matchRepository;
        this.matchBanRepository = matchBanRepository;
        this.matchCredentialsRepository = matchCredentialsRepository;
        this.scoreSubmissionRepository = scoreSubmissionRepository;
        this.teamQueryService = teamQueryService;
        this.tournamentQueryService = tournamentQueryService;
        this.tournamentParticipantsQueryService = tournamentParticipantsQueryService;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public boolean canAccessRoom(UUID matchId, UUID requestingUserId) {
        if (requestingUserId == null) {
            return false;
        }
        return matchRepository.findById(matchId)
                .map(match -> {
                    Map<UUID, TeamView> teamsById = loadTeamsForMatch(match);
                    return isParticipant(teamsById, match, requestingUserId)
                            || isOrganizer(match.getTournamentId(), requestingUserId);
                })
                .orElse(false);
    }

    @Transactional(readOnly = true)
    public Optional<MatchRoomEvent> findPublicRoomEvent(UUID matchId) {
        return matchRepository.findById(matchId).map(match -> {
            Map<UUID, TeamView> teamsById = loadTeamsForMatch(match);
            TournamentResponse tournament = findTournamentOrThrow(match.getTournamentId());
            List<MatchBanEntity> bans = matchBanRepository.findByMatchIdOrderByBanOrderAsc(match.getId());
            List<BannedMapResponse> bannedMaps = bans.stream()
                    .map(ban -> new BannedMapResponse(ban.getMapName(), ban.getTeamId(), ban.getBanOrder()))
                    .toList();
            Set<String> bannedMapNames = bans.stream().map(MatchBanEntity::getMapName).collect(Collectors.toSet());
            List<String> remainingMaps = tournament.mapPool().stream()
                    .filter(map -> !bannedMapNames.contains(map))
                    .toList();
            boolean credentialsAvailable = matchCredentialsRepository.findByMatchId(match.getId()).isPresent();

            return new MatchRoomEvent(
                    match.getId(),
                    match.getTournamentId(),
                    match.getStatus(),
                    tournament.discipline(),
                    match.getReadyDeadlineAt(),
                    match.getBanDeadlineAt(),
                    toTeamState(findTeam(teamsById, match.getTeam1Id()), match.getTeam1Id(), match.isTeam1Ready()),
                    toTeamState(findTeam(teamsById, match.getTeam2Id()), match.getTeam2Id(), match.isTeam2Ready()),
                    match.getCurrentBanTurnTeamId(),
                    bannedMaps,
                    remainingMaps,
                    match.getDecidedMap(),
                    credentialsAvailable,
                    match.getWinnerTeamId(),
                    Instant.now(clock)
            );
        });
    }

    @Transactional(readOnly = true)
    public MatchRoomResponse getRoom(UUID matchId, UUID requestingUserId) {
        MatchEntity match = findMatchOrThrow(matchId);
        Map<UUID, TeamView> teamsById = loadTeamsForMatch(match);
        if (!isParticipant(teamsById, match, requestingUserId)
                && !isOrganizer(match.getTournamentId(), requestingUserId)) {
            throw new MatchAccessDeniedException();
        }
        TournamentResponse tournament = findTournamentOrThrow(match.getTournamentId());
        return toRoomResponse(match, tournament, teamsById, requestingUserId);
    }

    @Transactional
    public ReadyResponse markReady(UUID matchId, UUID userId) {
        MatchEntity match = matchRepository.findByIdForUpdate(matchId)
                .orElseThrow(() -> new MatchNotFoundException(matchId));
        UUID captainTeamId = resolveCaptainTeamId(match, userId);
        boolean isTeam1 = captainTeamId.equals(match.getTeam1Id());

        if (match.getStatus() == MatchStatus.FORFEIT) {
            throw new ReadyCheckClosedException();
        }
        if (match.getStatus() == MatchStatus.COMPLETED || match.getStatus() == MatchStatus.DISPUTED) {
            throw new MatchNotInProgressException(
                    "Ready check is closed because the match is " + match.getStatus() + ".");
        }
        if (match.getStatus() == MatchStatus.PENDING && (match.getTeam1Id() == null || match.getTeam2Id() == null)) {
            throw new ReadyCheckClosedException("Match cannot begin Ready Check until both opposing teams are assigned.");
        }

        if (match.getStatus() == MatchStatus.PENDING || match.getStatus() == MatchStatus.READY_CHECK) {
            Instant now = Instant.now(clock);
            if (match.getStatus() == MatchStatus.READY_CHECK
                    && match.getReadyDeadlineAt() != null
                    && now.isAfter(match.getReadyDeadlineAt())) {
                throw new ReadyCheckClosedException();
            }
            if (match.getStatus() == MatchStatus.PENDING) {
                match.setStatus(MatchStatus.READY_CHECK);
                match.setReadyDeadlineAt(now.plus(READY_CHECK_WINDOW));
            }
            if (isTeam1) {
                match.setTeam1Ready(true);
            } else {
                match.setTeam2Ready(true);
            }
            if (match.isTeam1Ready() && match.isTeam2Ready()) {
                TournamentResponse tournament = findTournamentOrThrow(match.getTournamentId());
                startPreMatchPhase(match, tournament, now);
            }
            matchRepository.save(match);
            eventPublisher.publishEvent(new MatchRoomUpdatedEvent(match.getId()));
        }

        return new ReadyResponse(isTeam1 ? match.isTeam1Ready() : match.isTeam2Ready());
    }

    @Transactional
    public MatchRoomResponse banMap(UUID matchId, UUID userId, String mapName) {
        MatchEntity match = matchRepository.findByIdForUpdate(matchId)
                .orElseThrow(() -> new MatchNotFoundException(matchId));
        UUID captainTeamId = resolveCaptainTeamId(match, userId);

        if (match.getStatus() != MatchStatus.PICK_BAN) {
            throw new BanPhaseCompletedException();
        }
        if (!captainTeamId.equals(match.getCurrentBanTurnTeamId())) {
            throw new NotYourBanTurnException();
        }
        Instant now = Instant.now(clock);
        if (match.getBanDeadlineAt() != null && now.isAfter(match.getBanDeadlineAt())) {
            throw new BanTurnExpiredException();
        }

        TournamentResponse tournament = findTournamentOrThrow(match.getTournamentId());
        List<MatchBanEntity> existingBans = matchBanRepository.findByMatchIdOrderByBanOrderAsc(matchId);
        Set<String> bannedMapNames = existingBans.stream().map(MatchBanEntity::getMapName).collect(Collectors.toSet());

        String normalizedMapName = mapName.trim();
        if (!tournament.mapPool().contains(normalizedMapName) || bannedMapNames.contains(normalizedMapName)) {
            throw new MapAlreadyBannedException(normalizedMapName);
        }

        return recordBanAndAdvance(match, tournament, captainTeamId, normalizedMapName, existingBans, bannedMapNames, now, userId);
    }

    @Transactional
    public MatchRoomResponse autoBanRandomRemainingMap(UUID matchId) {
        MatchEntity match = matchRepository.findByIdForUpdate(matchId)
                .orElseThrow(() -> new MatchNotFoundException(matchId));
        Instant now = Instant.now(clock);
        if (match.getStatus() != MatchStatus.PICK_BAN
                || match.getBanDeadlineAt() == null
                || !now.isAfter(match.getBanDeadlineAt())) {
            return null;
        }
        TournamentResponse tournament = findTournamentOrThrow(match.getTournamentId());
        List<MatchBanEntity> existingBans = matchBanRepository.findByMatchIdOrderByBanOrderAsc(matchId);
        Set<String> bannedMapNames = existingBans.stream().map(MatchBanEntity::getMapName).collect(Collectors.toSet());
        List<String> availableMaps = tournament.mapPool().stream()
                .filter(map -> !bannedMapNames.contains(map))
                .toList();
        if (availableMaps.isEmpty()) {
            return null;
        }
        String selectedMap = availableMaps.get(ThreadLocalRandom.current().nextInt(availableMaps.size()));
        UUID actingTeamId = match.getCurrentBanTurnTeamId() != null ? match.getCurrentBanTurnTeamId() : match.getTeam1Id();
        return recordBanAndAdvance(match, tournament, actingTeamId, selectedMap, existingBans, bannedMapNames, now, null);
    }

    private MatchRoomResponse recordBanAndAdvance(
            MatchEntity match,
            TournamentResponse tournament,
            UUID actingTeamId,
            String mapName,
            List<MatchBanEntity> existingBans,
            Set<String> bannedMapNames,
            Instant now,
            UUID requestingUserId) {
        MatchBanEntity ban = new MatchBanEntity();
        ban.setMatchId(match.getId());
        ban.setTeamId(actingTeamId);
        ban.setMapName(mapName);
        ban.setBanOrder(existingBans.size() + 1);
        matchBanRepository.save(ban);

        List<String> remainingMaps = tournament.mapPool().stream()
                .filter(map -> !bannedMapNames.contains(map) && !map.equals(mapName))
                .toList();

        if (remainingMaps.size() == 1) {
            match.setDecidedMap(remainingMaps.get(0));
            match.setStatus(MatchStatus.IN_PROGRESS);
            match.setCurrentBanTurnTeamId(null);
            match.setBanDeadlineAt(null);
            generateCredentials(match, tournament);
        } else {
            UUID otherTeamId = actingTeamId.equals(match.getTeam1Id()) ? match.getTeam2Id() : match.getTeam1Id();
            match.setCurrentBanTurnTeamId(otherTeamId);
            match.setBanDeadlineAt(now.plus(BAN_TURN_WINDOW));
        }
        matchRepository.save(match);
        eventPublisher.publishEvent(new MatchRoomUpdatedEvent(match.getId()));

        Map<UUID, TeamView> teamsById = loadTeamsForMatch(match);
        return toRoomResponse(match, tournament, teamsById, requestingUserId);
    }

    @Transactional(readOnly = true)
    public MatchCredentialsResponse getCredentials(UUID matchId, UUID requestingUserId) {
        MatchEntity match = findMatchOrThrow(matchId);
        Map<UUID, TeamView> teamsById = loadTeamsForMatch(match);
        if (!isParticipant(teamsById, match, requestingUserId)) {
            throw new MatchAccessDeniedException();
        }

        MatchCredentialsEntity credentials = matchCredentialsRepository.findByMatchId(matchId)
                .orElseThrow(MatchNotInProgressException::new);
        TournamentResponse tournament = findTournamentOrThrow(match.getTournamentId());

        return new MatchCredentialsResponse(
                tournament.discipline(),
                credentials.getCs2ConnectString(),
                credentials.getBrawlStarsCode(),
                credentials.getChessGameUrl(),
                match.getDecidedMap()
        );
    }

    private void startPreMatchPhase(MatchEntity match, TournamentResponse tournament, Instant now) {
        if (tournament.discipline() == Discipline.CHESS) {
            match.setStatus(MatchStatus.IN_PROGRESS);
            generateCredentials(match, tournament);
            return;
        }

        match.setStatus(MatchStatus.PICK_BAN);
        UUID firstTurnTeamId = ThreadLocalRandom.current().nextBoolean() ? match.getTeam1Id() : match.getTeam2Id();
        match.setCurrentBanTurnTeamId(firstTurnTeamId);
        match.setBanDeadlineAt(now.plus(BAN_TURN_WINDOW));
    }

    private void generateCredentials(MatchEntity match, TournamentResponse tournament) {
        if (matchCredentialsRepository.findByMatchId(match.getId()).isPresent()) {
            return;
        }

        MatchCredentialsEntity credentials = new MatchCredentialsEntity();
        credentials.setMatchId(match.getId());
        switch (tournament.discipline()) {
            case CS2 -> {
                String serverConnect = tournament.cs2ServerConnect();
                credentials.setCs2ConnectString(
                        serverConnect == null || serverConnect.isBlank() ? FALLBACK_CS2_CONNECT : serverConnect.trim());
            }
            case BRAWL_STARS -> credentials.setBrawlStarsCode(generateRoomCode());
            case CHESS -> credentials.setChessGameUrl("https://www.chess.com/live/" + match.getId());
        }
        matchCredentialsRepository.save(credentials);
    }

    private String generateRoomCode() {
        StringBuilder code = new StringBuilder(ROOM_CODE_LENGTH);
        for (int i = 0; i < ROOM_CODE_LENGTH; i++) {
            int index = ThreadLocalRandom.current().nextInt(ROOM_CODE_ALPHABET.length());
            code.append(ROOM_CODE_ALPHABET.charAt(index));
        }
        return code.toString();
    }

    private Map<UUID, TeamView> loadTeamsForMatch(MatchEntity match) {
        Set<UUID> teamIds = Stream.of(match.getTeam1Id(), match.getTeam2Id())
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        return teamIds.isEmpty() ? Map.of() : teamQueryService.findTeamsByIds(teamIds);
    }

    private TeamView findTeam(Map<UUID, TeamView> teamsById, UUID teamId) {
        return teamId == null ? null : teamsById.get(teamId);
    }

    private UUID resolveCaptainTeamId(MatchEntity match, UUID userId) {
        Map<UUID, TeamView> teamsById = loadTeamsForMatch(match);
        TeamView team1 = findTeam(teamsById, match.getTeam1Id());
        TeamView team2 = findTeam(teamsById, match.getTeam2Id());
        if (team1 != null && userId.equals(team1.captainId())) {
            return match.getTeam1Id();
        }
        if (team2 != null && userId.equals(team2.captainId())) {
            return match.getTeam2Id();
        }
        throw new OnlyCaptainAllowedException();
    }

    private boolean isOrganizer(UUID tournamentId, UUID userId) {
        return tournamentParticipantsQueryService.findOrganizerId(tournamentId)
                .map(userId::equals)
                .orElse(false);
    }

    private UUID resolveParticipantTeamId(Map<UUID, TeamView> teamsById, MatchEntity match, UUID userId) {
        if (userId == null) {
            return null;
        }
        if (isMember(findTeam(teamsById, match.getTeam1Id()), userId)) {
            return match.getTeam1Id();
        }
        if (isMember(findTeam(teamsById, match.getTeam2Id()), userId)) {
            return match.getTeam2Id();
        }
        return null;
    }

    private boolean isParticipant(Map<UUID, TeamView> teamsById, MatchEntity match, UUID userId) {
        return userId != null && (isMember(findTeam(teamsById, match.getTeam1Id()), userId)
                || isMember(findTeam(teamsById, match.getTeam2Id()), userId));
    }

    private boolean isMember(TeamView team, UUID userId) {
        return team != null && team.members().stream().anyMatch(member -> member.userId().equals(userId));
    }

    private MatchRoomResponse toRoomResponse(
            MatchEntity match,
            TournamentResponse tournament,
            Map<UUID, TeamView> teamsById,
            UUID requestingUserId) {
        List<MatchBanEntity> bans = matchBanRepository.findByMatchIdOrderByBanOrderAsc(match.getId());
        List<BannedMapResponse> bannedMaps = bans.stream()
                .map(ban -> new BannedMapResponse(ban.getMapName(), ban.getTeamId(), ban.getBanOrder()))
                .toList();
        Set<String> bannedMapNames = bans.stream().map(MatchBanEntity::getMapName).collect(Collectors.toSet());
        List<String> remainingMaps = tournament.mapPool().stream()
                .filter(map -> !bannedMapNames.contains(map))
                .toList();

        UUID callerTeamId = resolveParticipantTeamId(teamsById, match, requestingUserId);
        MatchCredentialsResponse credentials = null;
        if (callerTeamId != null) {
            credentials = matchCredentialsRepository.findByMatchId(match.getId())
                    .map(entity -> new MatchCredentialsResponse(
                            tournament.discipline(),
                            entity.getCs2ConnectString(),
                            entity.getBrawlStarsCode(),
                            entity.getChessGameUrl(),
                            match.getDecidedMap()
                    ))
                    .orElse(null);
        }
        boolean ownResultReported = callerTeamId != null
                && scoreSubmissionRepository.existsByMatchIdAndTeamId(match.getId(), callerTeamId);

        return new MatchRoomResponse(
                match.getId(),
                match.getStatus(),
                tournament.discipline(),
                match.getReadyDeadlineAt(),
                match.getBanDeadlineAt(),
                toTeamState(findTeam(teamsById, match.getTeam1Id()), match.getTeam1Id(), match.isTeam1Ready()),
                toTeamState(findTeam(teamsById, match.getTeam2Id()), match.getTeam2Id(), match.isTeam2Ready()),
                match.getCurrentBanTurnTeamId(),
                bannedMaps,
                remainingMaps,
                match.getDecidedMap(),
                credentials,
                ownResultReported
        );
    }

    private MatchTeamStateResponse toTeamState(TeamView team, UUID teamId, boolean isReady) {
        String name = team != null ? team.name() : null;
        return new MatchTeamStateResponse(teamId, name, isReady);
    }

    private MatchEntity findMatchOrThrow(UUID matchId) {
        return matchRepository.findById(matchId).orElseThrow(() -> new MatchNotFoundException(matchId));
    }

    private TournamentResponse findTournamentOrThrow(UUID tournamentId) {
        return tournamentQueryService.findTournamentById(tournamentId)
                .orElseThrow(() -> new IllegalStateException(
                        "Match references tournament '" + tournamentId + "' which no longer exists."));
    }
}

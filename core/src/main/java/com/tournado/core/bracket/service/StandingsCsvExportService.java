package com.tournado.core.bracket.service;

import com.tournado.core.bracket.domain.BracketEntity;
import com.tournado.core.bracket.exception.TournamentNotCompletedException;
import com.tournado.core.bracket.repository.BracketRepository;
import com.tournado.core.matches.service.BracketMatchView;
import com.tournado.core.matches.service.MatchBracketService;
import com.tournado.core.teams.service.TeamMemberView;
import com.tournado.core.teams.service.TeamQueryService;
import com.tournado.core.teams.service.TeamView;
import com.tournado.core.tournaments.api.dto.TournamentResponse;
import com.tournado.core.tournaments.domain.TournamentStatus;
import com.tournado.core.tournaments.exception.OnlyOrganizerAllowedException;
import com.tournado.core.tournaments.exception.TournamentNotFoundException;
import com.tournado.core.tournaments.service.RosterEntryView;
import com.tournado.core.tournaments.service.TournamentParticipantsQueryService;
import com.tournado.core.tournaments.service.TournamentQueryService;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * US-36: exports completed tournament standings and locked rosters as UTF-8 BOM CSV for Excel/Google Sheets.
 */
@Service
public class StandingsCsvExportService {

    private static final String UTF8_BOM = "\uFEFF";

    private final TournamentQueryService tournamentQueryService;
    private final TournamentParticipantsQueryService tournamentParticipantsQueryService;
    private final BracketRepository bracketRepository;
    private final MatchBracketService matchBracketService;
    private final TeamQueryService teamQueryService;

    public StandingsCsvExportService(
            TournamentQueryService tournamentQueryService,
            TournamentParticipantsQueryService tournamentParticipantsQueryService,
            BracketRepository bracketRepository,
            MatchBracketService matchBracketService,
            TeamQueryService teamQueryService) {
        this.tournamentQueryService = tournamentQueryService;
        this.tournamentParticipantsQueryService = tournamentParticipantsQueryService;
        this.bracketRepository = bracketRepository;
        this.matchBracketService = matchBracketService;
        this.teamQueryService = teamQueryService;
    }

    @Transactional(readOnly = true)
    public byte[] exportStandingsCsv(UUID tournamentId, UUID actorUserId) {
        Objects.requireNonNull(tournamentId, "tournamentId must not be null");
        Objects.requireNonNull(actorUserId, "actorUserId must not be null");

        TournamentResponse tournament = tournamentQueryService.findTournamentById(tournamentId)
                .orElseThrow(() -> new TournamentNotFoundException(tournamentId));
        UUID organizerId = tournamentParticipantsQueryService.findOrganizerId(tournamentId).orElse(null);
        if (!actorUserId.equals(organizerId)) {
            throw new OnlyOrganizerAllowedException();
        }
        if (tournament.status() != TournamentStatus.COMPLETED) {
            throw new TournamentNotCompletedException(tournamentId);
        }

        BracketEntity bracket = bracketRepository.findByTournamentId(tournamentId).orElse(null);
        List<BracketMatchView> matches = bracket == null
                ? List.of()
                : matchBracketService.findMatchesByTournamentId(tournamentId);

        List<UUID> orderedTeamIds = computePlacementOrder(bracket, matches);
        Map<UUID, TeamView> teamsById = orderedTeamIds.isEmpty()
                ? Map.of()
                : teamQueryService.findTeamsByIds(new HashSet<>(orderedTeamIds));
        Map<UUID, List<RosterEntryView>> lockedRostersByTeamId = orderedTeamIds.isEmpty()
                ? Map.of()
                : tournamentParticipantsQueryService.findLockedRostersByTournamentId(tournamentId);

        StringBuilder csv = new StringBuilder();
        csv.append(UTF8_BOM).append("Place,Team Name,Players\n");

        for (int i = 0; i < orderedTeamIds.size(); i++) {
            UUID teamId = orderedTeamIds.get(i);
            TeamView team = teamsById.get(teamId);
            String teamName = team != null ? team.name() : "Unknown Team";
            String players = resolvePlayersColumn(lockedRostersByTeamId.getOrDefault(teamId, List.of()), team);
            csv.append(i + 1)
                    .append(',')
                    .append(escapeCsv(teamName))
                    .append(',')
                    .append(escapeCsv(players))
                    .append('\n');
        }

        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    private List<UUID> computePlacementOrder(BracketEntity bracket, List<BracketMatchView> matches) {
        if (bracket == null || matches.isEmpty()) {
            return List.of();
        }
        Set<UUID> ordered = new LinkedHashSet<>();

        BracketMatchView finalMatch = matches.stream()
                .filter(m -> m.roundNumber() == bracket.getTotalRounds() && m.matchOrder() == 1)
                .findFirst()
                .orElse(null);
        if (finalMatch != null && finalMatch.winnerTeamId() != null) {
            ordered.add(finalMatch.winnerTeamId());
            UUID runnerUp = resolveLoser(finalMatch);
            if (runnerUp != null) {
                ordered.add(runnerUp);
            }
        }

        for (int round = bracket.getTotalRounds() - 1; round >= 1; round--) {
            int currentRound = round;
            matches.stream()
                    .filter(m -> m.roundNumber() == currentRound && !m.isBye())
                    .sorted(Comparator.comparingInt(BracketMatchView::matchOrder))
                    .map(this::resolveLoser)
                    .filter(Objects::nonNull)
                    .forEach(ordered::add);
        }

        matches.stream()
                .sorted(Comparator.comparingInt(BracketMatchView::roundNumber).reversed()
                        .thenComparingInt(BracketMatchView::matchOrder))
                .forEach(match -> {
                    if (match.team1Id() != null) {
                        ordered.add(match.team1Id());
                    }
                    if (match.team2Id() != null) {
                        ordered.add(match.team2Id());
                    }
                });

        return new ArrayList<>(ordered);
    }

    private UUID resolveLoser(BracketMatchView match) {
        if (match.winnerTeamId() == null) {
            return null;
        }
        if (match.winnerTeamId().equals(match.team1Id())) {
            return match.team2Id();
        }
        if (match.winnerTeamId().equals(match.team2Id())) {
            return match.team1Id();
        }
        return null;
    }

    private String resolvePlayersColumn(List<RosterEntryView> lockedRoster, TeamView team) {
        if (!lockedRoster.isEmpty()) {
            return lockedRoster.stream()
                    .map(RosterEntryView::displayName)
                    .collect(Collectors.joining(", "));
        }
        if (team != null && team.members() != null && !team.members().isEmpty()) {
            return team.members().stream()
                    .map(TeamMemberView::displayName)
                    .collect(Collectors.joining(", "));
        }
        return "";
    }

    private String escapeCsv(String value) {
        String safe = value == null ? "" : value;
        if (!safe.isEmpty()) {
            char first = safe.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
                safe = "'" + safe;
            }
        }
        boolean needsQuotes = safe.contains(",") || safe.contains("\"") || safe.contains("\n") || safe.contains("\r");
        if (!needsQuotes) {
            return safe;
        }
        return "\"" + safe.replace("\"", "\"\"") + "\"";
    }
}

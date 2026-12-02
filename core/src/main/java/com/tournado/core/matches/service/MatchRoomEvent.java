package com.tournado.core.matches.service;

import com.tournado.core.common.domain.Discipline;
import com.tournado.core.matches.api.dto.BannedMapResponse;
import com.tournado.core.matches.api.dto.MatchTeamStateResponse;
import com.tournado.core.matches.domain.MatchStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Payload broadcast on {@code /topic/matches/{matchId}/room} (ADR-0005).
 * Caller-sensitive credentials remain excluded from the public broadcast; clients fetch {@code /credentials}
 * once {@code credentialsAvailable} is {@code true}.
 */
public record MatchRoomEvent(
        UUID matchId,
        UUID tournamentId,
        MatchStatus status,
        Discipline discipline,
        Instant readyDeadlineAt,
        Instant banDeadlineAt,
        MatchTeamStateResponse team1,
        MatchTeamStateResponse team2,
        UUID currentBanTurnTeamId,
        List<BannedMapResponse> bannedMaps,
        List<String> remainingMaps,
        String decidedMap,
        boolean credentialsAvailable,
        UUID winnerTeamId,
        Instant occurredAt
) {
}

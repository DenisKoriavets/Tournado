package com.tournado.core.bracket.service;

import com.tournado.core.bracket.api.dto.BracketRoundDto;
import com.tournado.core.tournaments.domain.TournamentStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Payload broadcast on {@code /topic/tournaments/{tournamentId}/bracket} (ADR-0005).
 */
public record BracketUpdateEvent(
        UUID tournamentId,
        TournamentStatus status,
        List<BracketRoundDto> rounds,
        Instant occurredAt
) {
}

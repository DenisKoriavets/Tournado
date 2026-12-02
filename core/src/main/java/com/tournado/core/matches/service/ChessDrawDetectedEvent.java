package com.tournado.core.matches.service;

import java.util.UUID;

public record ChessDrawDetectedEvent(
        UUID matchId,
        UUID tournamentId,
        UUID initiatorTeamId,
        UUID initiatorUserId,
        String externalGameUrl
) {
}

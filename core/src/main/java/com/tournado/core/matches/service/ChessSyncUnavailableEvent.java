package com.tournado.core.matches.service;

import java.util.UUID;

public record ChessSyncUnavailableEvent(
        UUID tournamentId,
        UUID matchId
) {
}

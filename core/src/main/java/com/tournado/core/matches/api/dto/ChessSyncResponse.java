package com.tournado.core.matches.api.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record ChessSyncResponse(
        String externalGameUrl,
        BigDecimal whiteScore,
        BigDecimal blackScore,
        UUID winnerTeamId,
        String status
) {
}

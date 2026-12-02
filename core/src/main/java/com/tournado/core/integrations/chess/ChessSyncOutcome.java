package com.tournado.core.integrations.chess;

import java.math.BigDecimal;

public record ChessSyncOutcome(
        Status status,
        String externalGameUrl,
        String whiteUsername,
        String blackUsername,
        BigDecimal whiteScore,
        BigDecimal blackScore,
        String winnerUsername
) {
    public enum Status {
        FINISHED_WIN,
        DRAW,
        NOT_FOUND,
        UNAVAILABLE
    }

    public static ChessSyncOutcome finishedWin(
            String externalGameUrl,
            String whiteUsername,
            String blackUsername,
            BigDecimal whiteScore,
            BigDecimal blackScore,
            String winnerUsername) {
        return new ChessSyncOutcome(
                Status.FINISHED_WIN,
                externalGameUrl,
                whiteUsername,
                blackUsername,
                whiteScore,
                blackScore,
                winnerUsername
        );
    }

    public static ChessSyncOutcome draw(String externalGameUrl, String whiteUsername, String blackUsername) {
        return new ChessSyncOutcome(
                Status.DRAW,
                externalGameUrl,
                whiteUsername,
                blackUsername,
                new BigDecimal("0.5"),
                new BigDecimal("0.5"),
                null
        );
    }

    public static ChessSyncOutcome notFound() {
        return new ChessSyncOutcome(Status.NOT_FOUND, null, null, null, null, null, null);
    }

    public static ChessSyncOutcome unavailable() {
        return new ChessSyncOutcome(Status.UNAVAILABLE, null, null, null, null, null, null);
    }
}

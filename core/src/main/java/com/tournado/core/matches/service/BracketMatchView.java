package com.tournado.core.matches.service;

import com.tournado.core.matches.domain.MatchStatus;
import java.util.UUID;

public record BracketMatchView(
        UUID matchId,
        int roundNumber,
        int matchOrder,
        UUID team1Id,
        UUID team2Id,
        UUID winnerTeamId,
        MatchStatus status,
        boolean isBye,
        Integer team1Score,
        Integer team2Score
) {

    public BracketMatchView(
            UUID matchId,
            int roundNumber,
            int matchOrder,
            UUID team1Id,
            UUID team2Id,
            UUID winnerTeamId,
            MatchStatus status,
            boolean isBye) {
        this(matchId, roundNumber, matchOrder, team1Id, team2Id, winnerTeamId, status, isBye, null, null);
    }
}
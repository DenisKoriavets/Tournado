package com.tournado.core.integrations.chess;

import java.time.Instant;

/**
 * Queries Chess.com archives for the completed result between two tournament players (US-29).
 */
public interface ChessGameSyncClient {

    ChessSyncOutcome findMatchResult(String playerOneUsername, String playerTwoUsername, Instant matchStartedAt);
}

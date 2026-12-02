package com.tournado.core.tournaments.service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TournamentBracketService {

    /**
     * Validates organizer access, locks rosters if not yet snapshotted,
     * purges no-show (REGISTERED) teams to EXCLUDED, ensures >= 4 CHECKED_IN teams,
     * transitions tournament to IN_PROGRESS, and returns checked-in team IDs.
     */
    List<UUID> prepareAndStartTournament(UUID tournamentId, UUID actorUserId);

    /**
     * System-triggered tournament start (US-17 / US-18): locks rosters, purges no-shows, and transitions to
     * IN_PROGRESS only if at least {@code minTeams} teams confirmed check-in; otherwise preserves CHECK_IN_ACTIVE.
     */
    Optional<List<UUID>> prepareAndStartTournamentIfReady(UUID tournamentId, int minTeams);

    /**
     * Returns tournament IDs whose start_time_at has arrived and still require lifecycle processing.
     */
    List<UUID> findTournamentIdsDueForStart(Instant now);

    /**
     * Transitions tournament status to COMPLETED once the final match concludes.
     */
    void completeTournament(UUID tournamentId);
}
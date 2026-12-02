package com.tournado.core.tournaments.service;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Public read API for organizer ownership and locked rosters, used by disputes and standings export.
 */
public interface TournamentParticipantsQueryService {

    Optional<UUID> findOrganizerId(UUID tournamentId);

    /**
     * Roster snapshot taken at Roster Lock; empty if the team's roster has not been locked for this tournament.
     */
    List<RosterEntryView> findLockedRoster(UUID tournamentId, UUID teamId);

    /**
     * Batch-loads all locked rosters for a tournament keyed by team ID to avoid N+1 queries during CSV export.
     */
    Map<UUID, List<RosterEntryView>> findLockedRostersByTournamentId(UUID tournamentId);
}

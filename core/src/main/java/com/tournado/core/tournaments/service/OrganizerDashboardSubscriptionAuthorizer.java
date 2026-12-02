package com.tournado.core.tournaments.service;

import com.tournado.core.common.security.StompDestinationAuthorizer;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Enforces US-31 AC5 / BR-47: only the tournament organizer may subscribe to {@code /topic/tournaments/{id}/dashboard}.
 */
@Component
public class OrganizerDashboardSubscriptionAuthorizer implements StompDestinationAuthorizer {

    private static final Pattern DASHBOARD_TOPIC = Pattern.compile("^/topic/tournaments/([0-9a-fA-F-]{36})/dashboard$");

    private final TournamentParticipantsQueryService tournamentParticipantsQueryService;

    public OrganizerDashboardSubscriptionAuthorizer(
            TournamentParticipantsQueryService tournamentParticipantsQueryService) {
        this.tournamentParticipantsQueryService = tournamentParticipantsQueryService;
    }

    @Override
    public boolean supports(String destination) {
        return destination != null && DASHBOARD_TOPIC.matcher(destination).matches();
    }

    @Override
    public boolean isAllowed(String destination, UUID userId) {
        if (destination == null || userId == null) {
            return false;
        }
        Matcher matcher = DASHBOARD_TOPIC.matcher(destination);
        if (!matcher.matches()) {
            return false;
        }
        UUID tournamentId = UUID.fromString(matcher.group(1));
        return tournamentParticipantsQueryService.findOrganizerId(tournamentId)
                .map(userId::equals)
                .orElse(false);
    }
}

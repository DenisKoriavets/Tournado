package com.tournado.core.matches.service;

import com.tournado.core.common.security.StompDestinationAuthorizer;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Enforces {@code api-contracts.md} §6.1: only match participants or the tournament organizer may subscribe
 * to live match room updates on {@code /topic/matches/{id}/room}.
 */
@Component
public class MatchRoomSubscriptionAuthorizer implements StompDestinationAuthorizer {

    private static final Pattern ROOM_TOPIC = Pattern.compile("^/topic/matches/([0-9a-fA-F-]{36})/room$");

    private final MatchFlowService matchFlowService;

    public MatchRoomSubscriptionAuthorizer(MatchFlowService matchFlowService) {
        this.matchFlowService = matchFlowService;
    }

    @Override
    public boolean supports(String destination) {
        return destination != null && ROOM_TOPIC.matcher(destination).matches();
    }

    @Override
    public boolean isAllowed(String destination, UUID userId) {
        if (destination == null || userId == null) {
            return false;
        }
        Matcher matcher = ROOM_TOPIC.matcher(destination);
        if (!matcher.matches()) {
            return false;
        }
        UUID matchId = UUID.fromString(matcher.group(1));
        return matchFlowService.canAccessRoom(matchId, userId);
    }
}

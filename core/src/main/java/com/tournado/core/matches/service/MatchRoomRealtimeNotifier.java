package com.tournado.core.matches.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessageSendingOperations;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Broadcasts public match-room snapshots after DB commit so subscribers never observe uncommitted state
 * and a broker hiccup never rolls back the match action.
 */
@Component
public class MatchRoomRealtimeNotifier {

    private static final Logger LOG = LoggerFactory.getLogger(MatchRoomRealtimeNotifier.class);

    private final SimpMessageSendingOperations messagingTemplate;
    private final MatchFlowService matchFlowService;

    public MatchRoomRealtimeNotifier(
            SimpMessageSendingOperations messagingTemplate,
            MatchFlowService matchFlowService) {
        this.messagingTemplate = messagingTemplate;
        this.matchFlowService = matchFlowService;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onMatchRoomUpdated(MatchRoomUpdatedEvent event) {
        try {
            matchFlowService.findPublicRoomEvent(event.matchId()).ifPresent(payload ->
                    messagingTemplate.convertAndSend("/topic/matches/" + event.matchId() + "/room", payload));
        } catch (RuntimeException ex) {
            LOG.warn("Failed to broadcast match room event for match {}", event.matchId(), ex);
        }
    }
}

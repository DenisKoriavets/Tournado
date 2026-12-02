package com.tournado.core.bracket.service;

import com.tournado.core.bracket.api.dto.BracketResponse;
import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessageSendingOperations;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Pushes updated bracket trees after transaction commit whenever a bracket is generated or a match advances/ends.
 */
@Component
public class BracketRealtimeNotifier {

    private static final Logger LOG = LoggerFactory.getLogger(BracketRealtimeNotifier.class);

    private final SimpMessageSendingOperations messagingTemplate;
    private final BracketService bracketService;
    private final Clock clock;

    public BracketRealtimeNotifier(
            SimpMessageSendingOperations messagingTemplate,
            BracketService bracketService,
            Clock clock) {
        this.messagingTemplate = messagingTemplate;
        this.bracketService = bracketService;
        this.clock = clock;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onBracketUpdated(BracketUpdatedEvent event) {
        try {
            BracketResponse bracket = bracketService.getBracket(event.tournamentId());
            BracketUpdateEvent payload = new BracketUpdateEvent(
                    bracket.tournamentId(),
                    bracket.status(),
                    bracket.rounds(),
                    Instant.now(clock)
            );
            messagingTemplate.convertAndSend("/topic/tournaments/" + event.tournamentId() + "/bracket", payload);
        } catch (RuntimeException ex) {
            LOG.warn("Failed to broadcast bracket update for tournament {}", event.tournamentId(), ex);
        }
    }
}

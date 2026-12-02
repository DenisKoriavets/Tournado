package com.tournado.core.bracket.service;

import com.tournado.core.bracket.api.dto.BracketResponse;
import com.tournado.core.tournaments.domain.TournamentStatus;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.SimpMessageSendingOperations;

import static com.tournado.core.bracket.BracketTestResources.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BracketRealtimeNotifierTest {

    @Mock
    private SimpMessageSendingOperations messagingTemplate;

    @Mock
    private BracketService bracketService;

    private BracketRealtimeNotifier notifier;

    @BeforeEach
    void setUp() {
        notifier = new BracketRealtimeNotifier(
                messagingTemplate,
                bracketService,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void givenBracketUpdatedEvent_onBracketUpdated_shouldBroadcastToBracketTopic() {
        BracketResponse bracketResponse = new BracketResponse(TOURNAMENT_ID, TournamentStatus.IN_PROGRESS, List.of());
        when(bracketService.getBracket(TOURNAMENT_ID)).thenReturn(bracketResponse);
        BracketUpdateEvent expected = new BracketUpdateEvent(
                TOURNAMENT_ID,
                TournamentStatus.IN_PROGRESS,
                List.of(),
                NOW
        );

        notifier.onBracketUpdated(new BracketUpdatedEvent(TOURNAMENT_ID));

        verify(messagingTemplate).convertAndSend("/topic/tournaments/" + TOURNAMENT_ID + "/bracket", expected);
    }

    @Test
    void givenBrokerFailure_onBracketUpdated_shouldSwallowError() {
        when(bracketService.getBracket(TOURNAMENT_ID))
                .thenReturn(new BracketResponse(TOURNAMENT_ID, TournamentStatus.IN_PROGRESS, List.of()));
        doThrow(new MessagingException("broker down"))
                .when(messagingTemplate)
                .convertAndSend(anyString(), any(Object.class));

        assertThatCode(() -> notifier.onBracketUpdated(new BracketUpdatedEvent(TOURNAMENT_ID)))
                .doesNotThrowAnyException();
    }
}

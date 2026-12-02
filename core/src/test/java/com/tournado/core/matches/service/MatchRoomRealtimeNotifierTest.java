package com.tournado.core.matches.service;

import com.tournado.core.common.domain.Discipline;
import com.tournado.core.matches.api.dto.MatchTeamStateResponse;
import com.tournado.core.matches.domain.MatchStatus;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.SimpMessageSendingOperations;

import static com.tournado.core.matches.MatchTestResources.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MatchRoomRealtimeNotifierTest {

    @Mock
    private SimpMessageSendingOperations messagingTemplate;

    @Mock
    private MatchFlowService matchFlowService;

    private MatchRoomRealtimeNotifier notifier;

    @BeforeEach
    void setUp() {
        notifier = new MatchRoomRealtimeNotifier(messagingTemplate, matchFlowService);
    }

    @Test
    void givenMatchUpdatedEvent_onMatchRoomUpdated_shouldBroadcastToRoomTopic() {
        MatchRoomEvent eventPayload = new MatchRoomEvent(
                MATCH_ID,
                CS2_TOURNAMENT_ID,
                MatchStatus.PICK_BAN,
                Discipline.CS2,
                NOW.plusSeconds(600L),
                NOW.plusSeconds(30L),
                new MatchTeamStateResponse(TEAM1_ID, TEAM1_NAME, true),
                new MatchTeamStateResponse(TEAM2_ID, TEAM2_NAME, true),
                TEAM1_ID,
                List.of(),
                CS2_MAP_POOL,
                null,
                false,
                null,
                NOW
        );
        when(matchFlowService.findPublicRoomEvent(MATCH_ID)).thenReturn(Optional.of(eventPayload));

        notifier.onMatchRoomUpdated(new MatchRoomUpdatedEvent(MATCH_ID));

        verify(messagingTemplate).convertAndSend("/topic/matches/" + MATCH_ID + "/room", eventPayload);
    }

    @Test
    void givenBrokerFailure_onMatchRoomUpdated_shouldSwallowErrorAndNotFailTransaction() {
        MatchRoomEvent eventPayload = new MatchRoomEvent(
                MATCH_ID,
                CS2_TOURNAMENT_ID,
                MatchStatus.READY_CHECK,
                Discipline.CS2,
                NOW.plusSeconds(600L),
                null,
                new MatchTeamStateResponse(TEAM1_ID, TEAM1_NAME, true),
                new MatchTeamStateResponse(TEAM2_ID, TEAM2_NAME, false),
                null,
                List.of(),
                CS2_MAP_POOL,
                null,
                false,
                null,
                NOW
        );
        when(matchFlowService.findPublicRoomEvent(MATCH_ID)).thenReturn(Optional.of(eventPayload));
        doThrow(new MessagingException("broker down"))
                .when(messagingTemplate)
                .convertAndSend(anyString(), any(Object.class));

        assertThatCode(() -> notifier.onMatchRoomUpdated(new MatchRoomUpdatedEvent(MATCH_ID)))
                .doesNotThrowAnyException();
    }
}

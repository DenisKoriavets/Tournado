package com.tournado.core.common.security;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class JwtStompChannelInterceptorTest {

    private static final UUID USER_ID = UUID.fromString("e4b2d184-f376-476c-9226-64d852a39a01");
    private static final UUID TOURNAMENT_ID = UUID.fromString("9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d");
    private static final Instant NOW = Instant.parse("2026-11-22T12:00:00Z");

    @Mock
    private StompDestinationAuthorizer dashboardAuthorizer;

    @Mock
    private MessageChannel channel;

    private JwtTokenService jwtTokenService;
    private JwtStompChannelInterceptor interceptor;

    @BeforeEach
    void setUp() {
        JwtProperties props = new JwtProperties(
                "tournado-test-jwt-secret-key-at-least-32-chars",
                3600L,
                "X-Auth-Token"
        );
        jwtTokenService = new JwtTokenService(props, Clock.fixed(NOW, ZoneOffset.UTC));
        interceptor = new JwtStompChannelInterceptor(jwtTokenService, props, List.of(dashboardAuthorizer));
    }

    @Test
    void givenValidBearerOnConnect_preSend_shouldAttachStompPrincipal() {
        AuthenticatedUser user = new AuthenticatedUser(USER_ID, "Organizer", "org@ukma.edu.ua", null);
        String token = jwtTokenService.generateToken(user);
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.setNativeHeader("Authorization", "Bearer " + token);
        accessor.setLeaveMutable(true);
        Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        Message<?> result = interceptor.preSend(message, channel);

        StompHeaderAccessor updated = StompHeaderAccessor.wrap(result);
        assertThat(updated.getUser()).isEqualTo(new StompPrincipal(user));
    }

    @Test
    void givenUnauthorizedSubscriber_preSend_shouldThrowAccessDeniedException() {
        String destination = "/topic/tournaments/" + TOURNAMENT_ID + "/dashboard";
        AuthenticatedUser viewer = new AuthenticatedUser(USER_ID, "Viewer", null, null);
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination(destination);
        accessor.setUser(new StompPrincipal(viewer));
        Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        when(dashboardAuthorizer.supports(destination)).thenReturn(true);
        when(dashboardAuthorizer.isAllowed(destination, USER_ID)).thenReturn(false);

        assertThatThrownBy(() -> interceptor.preSend(message, channel))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void givenOrganizerSubscriber_preSend_shouldAllowSubscription() {
        String destination = "/topic/tournaments/" + TOURNAMENT_ID + "/dashboard";
        AuthenticatedUser organizer = new AuthenticatedUser(USER_ID, "Organizer", null, null);
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination(destination);
        accessor.setUser(new StompPrincipal(organizer));
        Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        when(dashboardAuthorizer.supports(destination)).thenReturn(true);
        when(dashboardAuthorizer.isAllowed(destination, USER_ID)).thenReturn(true);

        Message<?> result = interceptor.preSend(message, channel);

        assertThat(result).isSameAs(message);
    }
}

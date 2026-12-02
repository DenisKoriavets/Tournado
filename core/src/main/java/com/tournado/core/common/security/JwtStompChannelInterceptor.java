package com.tournado.core.common.security;

import com.tournado.core.common.exception.SessionExpiredException;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

/**
 * Resolves the authenticated {@link StompPrincipal} on STOMP CONNECT from native headers or the HTTP handshake token,
 * and enforces module-supplied destination authorization on STOMP SUBSCRIBE frames.
 */
@Component
public class JwtStompChannelInterceptor implements ChannelInterceptor {

    public static final String AUTH_ERROR_ATTR = "tournado.ws.authError";
    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtTokenService jwtTokenService;
    private final JwtProperties jwtProperties;
    private final List<StompDestinationAuthorizer> destinationAuthorizers;

    public JwtStompChannelInterceptor(JwtTokenService jwtTokenService, JwtProperties jwtProperties) {
        this(jwtTokenService, jwtProperties, List.of());
    }

    @Autowired
    public JwtStompChannelInterceptor(
            JwtTokenService jwtTokenService,
            JwtProperties jwtProperties,
            List<StompDestinationAuthorizer> destinationAuthorizers) {
        this.jwtTokenService = jwtTokenService;
        this.jwtProperties = jwtProperties;
        this.destinationAuthorizers = destinationAuthorizers;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null) {
            return message;
        }
        if (StompCommand.CONNECT.equals(accessor.getCommand())) {
            authenticateConnect(accessor);
        } else if (StompCommand.SUBSCRIBE.equals(accessor.getCommand())) {
            authorizeSubscribe(accessor);
        }
        return message;
    }

    private void authenticateConnect(StompHeaderAccessor accessor) {
        String token = resolveToken(accessor);
        if (token == null || token.isBlank()) {
            return;
        }

        try {
            jwtTokenService.parseToken(token).ifPresent(user -> accessor.setUser(new StompPrincipal(user)));
        } catch (SessionExpiredException ex) {
            Map<String, Object> sessionAttributes = accessor.getSessionAttributes();
            if (sessionAttributes != null) {
                sessionAttributes.put(AUTH_ERROR_ATTR, ex.getCode());
            }
        }
    }

    private void authorizeSubscribe(StompHeaderAccessor accessor) {
        String destination = accessor.getDestination();
        if (destination == null || destinationAuthorizers.isEmpty()) {
            return;
        }
        UUID userId = resolveUserId(accessor.getUser());
        for (StompDestinationAuthorizer authorizer : destinationAuthorizers) {
            if (authorizer.supports(destination) && !authorizer.isAllowed(destination, userId)) {
                throw new AccessDeniedException("Not authorized to subscribe to destination: " + destination);
            }
        }
    }

    private UUID resolveUserId(Principal principal) {
        if (principal instanceof StompPrincipal stompPrincipal) {
            return stompPrincipal.user().userId();
        }
        if (principal != null) {
            try {
                return UUID.fromString(principal.getName());
            } catch (IllegalArgumentException ex) {
                return null;
            }
        }
        return null;
    }

    private String resolveToken(StompHeaderAccessor accessor) {
        String authHeader = firstNativeHeader(accessor, HttpHeaders.AUTHORIZATION, "authorization");
        if (authHeader != null && authHeader.startsWith(BEARER_PREFIX)) {
            return authHeader.substring(BEARER_PREFIX.length()).trim();
        }
        String cookieHeader = firstNativeHeader(accessor, jwtProperties.cookieName(), jwtProperties.cookieName().toLowerCase());
        if (cookieHeader != null && !cookieHeader.isBlank()) {
            return cookieHeader.trim();
        }
        Map<String, Object> sessionAttributes = accessor.getSessionAttributes();
        if (sessionAttributes != null) {
            Object handshakeToken = sessionAttributes.get(JwtStompHandshakeInterceptor.SESSION_TOKEN_ATTR);
            if (handshakeToken instanceof String token) {
                return token;
            }
        }
        return null;
    }

    private String firstNativeHeader(StompHeaderAccessor accessor, String primary, String fallback) {
        String value = accessor.getFirstNativeHeader(primary);
        if (value == null) {
            value = accessor.getFirstNativeHeader(fallback);
        }
        return value;
    }
}

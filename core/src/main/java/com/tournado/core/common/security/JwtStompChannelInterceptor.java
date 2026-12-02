package com.tournado.core.common.security;

import com.tournado.core.common.exception.SessionExpiredException;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;

/**
 * Resolves the authenticated {@link StompPrincipal} on STOMP CONNECT from native headers or the HTTP handshake token.
 * Anonymous connections remain allowed so public bracket viewers can subscribe to public topics, while
 * authenticated {@code /app/**} handlers enforce caller identity via {@link StompPrincipal}.
 */
@Component
public class JwtStompChannelInterceptor implements ChannelInterceptor {

    public static final String AUTH_ERROR_ATTR = "tournado.ws.authError";
    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtTokenService jwtTokenService;
    private final JwtProperties jwtProperties;

    public JwtStompChannelInterceptor(JwtTokenService jwtTokenService, JwtProperties jwtProperties) {
        this.jwtTokenService = jwtTokenService;
        this.jwtProperties = jwtProperties;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || !StompCommand.CONNECT.equals(accessor.getCommand())) {
            return message;
        }

        String token = resolveToken(accessor);
        if (token == null || token.isBlank()) {
            return message;
        }

        try {
            jwtTokenService.parseToken(token).ifPresent(user -> accessor.setUser(new StompPrincipal(user)));
        } catch (SessionExpiredException ex) {
            Map<String, Object> sessionAttributes = accessor.getSessionAttributes();
            if (sessionAttributes != null) {
                sessionAttributes.put(AUTH_ERROR_ATTR, ex.getCode());
            }
        }
        return message;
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

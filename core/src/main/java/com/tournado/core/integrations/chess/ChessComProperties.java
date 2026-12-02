package com.tournado.core.integrations.chess;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "tournado.integrations.chess-com")
public record ChessComProperties(
        String baseUrl,
        String userAgent,
        int timeoutSeconds
) {
}

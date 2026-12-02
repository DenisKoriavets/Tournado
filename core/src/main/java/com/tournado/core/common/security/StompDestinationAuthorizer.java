package com.tournado.core.common.security;

import java.util.UUID;

/**
 * Authorizes STOMP {@code SUBSCRIBE} frames for module-owned destinations without creating reverse dependencies
 * from {@code common} into domain modules (ADR-0003).
 */
public interface StompDestinationAuthorizer {

    boolean supports(String destination);

    boolean isAllowed(String destination, UUID userId);
}

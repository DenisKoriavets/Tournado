package com.tournado.core.common.security;

import java.security.Principal;

public record StompPrincipal(AuthenticatedUser user) implements Principal {

    @Override
    public String getName() {
        return user.userId().toString();
    }
}

package com.tournado.core.matches.exception;

import com.tournado.core.common.exception.DomainException;
import org.springframework.http.HttpStatus;

public class BanTurnExpiredException extends DomainException {

    public BanTurnExpiredException() {
        super(
                HttpStatus.CONFLICT,
                "BAN_TURN_EXPIRED",
                "The 30-second turn deadline for this map ban has already expired."
        );
    }
}

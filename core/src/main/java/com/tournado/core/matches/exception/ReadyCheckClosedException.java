package com.tournado.core.matches.exception;

import com.tournado.core.common.exception.DomainException;
import org.springframework.http.HttpStatus;

public class ReadyCheckClosedException extends DomainException {

    public ReadyCheckClosedException() {
        this("Ready check deadline (10 minutes) has already expired.");
    }

    public ReadyCheckClosedException(String message) {
        super(HttpStatus.CONFLICT, "READY_CHECK_CLOSED", message);
    }
}

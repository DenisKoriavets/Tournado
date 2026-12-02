package com.tournado.core.matches.exception;

import com.tournado.core.common.exception.DomainException;
import org.springframework.http.HttpStatus;

public class ChessApiUnavailableException extends DomainException {

    public ChessApiUnavailableException() {
        super(
                HttpStatus.BAD_GATEWAY,
                "CHESS_API_UNAVAILABLE",
                "Chess.com archive service is currently unavailable. Please retry shortly."
        );
    }
}

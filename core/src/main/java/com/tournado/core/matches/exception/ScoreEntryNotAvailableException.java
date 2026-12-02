package com.tournado.core.matches.exception;

import com.tournado.core.common.exception.DomainException;
import org.springframework.http.HttpStatus;

public class ScoreEntryNotAvailableException extends DomainException {

    public ScoreEntryNotAvailableException() {
        this("Manual score entry is not available for Chess.com matches; the result is imported automatically.");
    }

    public ScoreEntryNotAvailableException(String message) {
        super(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "SCORE_ENTRY_NOT_AVAILABLE",
                message
        );
    }
}

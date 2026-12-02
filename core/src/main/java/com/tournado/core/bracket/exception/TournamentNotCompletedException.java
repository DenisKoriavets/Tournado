package com.tournado.core.bracket.exception;

import com.tournado.core.common.exception.DomainException;
import java.util.UUID;
import org.springframework.http.HttpStatus;

public class TournamentNotCompletedException extends DomainException {

    public TournamentNotCompletedException(UUID tournamentId) {
        super(
                HttpStatus.CONFLICT,
                "TOURNAMENT_NOT_COMPLETED",
                "Tournament '" + tournamentId + "' must be completed before exporting standings."
        );
    }
}

package com.tournado.core.matches.api;

import com.tournado.core.common.exception.DomainException;
import com.tournado.core.common.exception.InvalidParam;
import com.tournado.core.common.exception.SessionExpiredException;
import com.tournado.core.common.exception.UnauthorizedException;
import com.tournado.core.common.security.JwtStompChannelInterceptor;
import com.tournado.core.common.security.StompPrincipal;
import com.tournado.core.matches.api.dto.BanMapRequest;
import com.tournado.core.matches.api.dto.ReadyStompRequest;
import com.tournado.core.matches.service.MatchFlowService;
import jakarta.validation.Valid;
import java.net.URI;
import java.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionFailedException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.messaging.converter.MessageConversionException;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.handler.annotation.support.MethodArgumentNotValidException;
import org.springframework.messaging.handler.annotation.support.MethodArgumentTypeMismatchException;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.stereotype.Controller;

/**
 * STOMP message handlers for live Match Room actions (Ready Check and Map Veto, ADR-0005).
 */
@Controller
public class MatchStompController {

    private static final String ERROR_BASE_URL = "https://tournado.ua/errors/";

    private final MatchFlowService matchFlowService;
    private final Clock clock;

    @Autowired
    public MatchStompController(MatchFlowService matchFlowService, Clock clock) {
        this.matchFlowService = matchFlowService;
        this.clock = clock;
    }

    @MessageMapping("/matches/{matchId}/ready")
    public void markReady(
            @DestinationVariable UUID matchId,
            @Payload(required = false) ReadyStompRequest request,
            Principal principal,
            SimpMessageHeaderAccessor headerAccessor) {
        UUID userId = requireUserId(principal, headerAccessor);
        if (request != null && Boolean.FALSE.equals(request.isReady())) {
            throw new IllegalArgumentException("isReady must be true when marking ready.");
        }
        matchFlowService.markReady(matchId, userId);
    }

    void markReady(UUID matchId, ReadyStompRequest request, Principal principal) {
        markReady(matchId, request, principal, null);
    }

    @MessageMapping("/matches/{matchId}/ban")
    public void banMap(
            @DestinationVariable UUID matchId,
            @Valid @Payload BanMapRequest request,
            Principal principal,
            SimpMessageHeaderAccessor headerAccessor) {
        UUID userId = requireUserId(principal, headerAccessor);
        matchFlowService.banMap(matchId, userId, request.mapName());
    }

    void banMap(UUID matchId, BanMapRequest request, Principal principal) {
        banMap(matchId, request, principal, null);
    }

    @MessageExceptionHandler(DomainException.class)
    @SendToUser("/queue/errors")
    public ProblemDetail handleDomainException(DomainException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(ex.getStatus(), ex.getMessage());
        problem.setType(URI.create(ERROR_BASE_URL + ex.getCode()));
        problem.setTitle(ex.getStatus().getReasonPhrase());
        problem.setProperty("code", ex.getCode());
        problem.setProperty("timestamp", Instant.now(clock));
        if (!ex.getInvalidParams().isEmpty()) {
            problem.setProperty("invalidParams", ex.getInvalidParams());
        }
        return problem;
    }

    @MessageExceptionHandler(MethodArgumentNotValidException.class)
    @SendToUser("/queue/errors")
    public ProblemDetail handleValidationException(MethodArgumentNotValidException ex) {
        List<InvalidParam> invalidParams = ex.getBindingResult() == null
                ? List.of()
                : ex.getBindingResult().getFieldErrors().stream()
                        .map(fieldError -> new InvalidParam(fieldError.getField(), fieldError.getDefaultMessage()))
                        .toList();
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                "Request payload contains " + invalidParams.size() + " validation constraint violations");
        problem.setType(URI.create(ERROR_BASE_URL + "VALIDATION_FAILED"));
        problem.setTitle(HttpStatus.BAD_REQUEST.getReasonPhrase());
        problem.setProperty("code", "VALIDATION_FAILED");
        problem.setProperty("timestamp", Instant.now(clock));
        problem.setProperty("invalidParams", invalidParams);
        return problem;
    }

    @MessageExceptionHandler({
            IllegalArgumentException.class,
            MessageConversionException.class,
            ConversionFailedException.class,
            MethodArgumentTypeMismatchException.class
    })
    @SendToUser("/queue/errors")
    public ProblemDetail handleBadPayload(Exception ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                ex.getMessage() != null ? ex.getMessage() : "Malformed STOMP payload");
        problem.setType(URI.create(ERROR_BASE_URL + "VALIDATION_FAILED"));
        problem.setTitle(HttpStatus.BAD_REQUEST.getReasonPhrase());
        problem.setProperty("code", "VALIDATION_FAILED");
        problem.setProperty("timestamp", Instant.now(clock));
        return problem;
    }

    private UUID requireUserId(Principal principal, SimpMessageHeaderAccessor headerAccessor) {
        if (principal instanceof StompPrincipal stompPrincipal) {
            return stompPrincipal.user().userId();
        }
        if (principal != null) {
            return UUID.fromString(principal.getName());
        }
        if (headerAccessor != null) {
            Map<String, Object> sessionAttributes = headerAccessor.getSessionAttributes();
            if (sessionAttributes != null
                    && "SESSION_EXPIRED".equals(sessionAttributes.get(JwtStompChannelInterceptor.AUTH_ERROR_ATTR))) {
                throw new SessionExpiredException();
            }
        }
        throw new UnauthorizedException();
    }
}

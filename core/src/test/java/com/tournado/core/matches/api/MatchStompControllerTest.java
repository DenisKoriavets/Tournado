package com.tournado.core.matches.api;

import com.tournado.core.common.exception.UnauthorizedException;
import com.tournado.core.common.security.StompPrincipal;
import com.tournado.core.matches.api.dto.BanMapRequest;
import com.tournado.core.matches.api.dto.ReadyStompRequest;
import com.tournado.core.matches.exception.NotYourBanTurnException;
import com.tournado.core.matches.service.MatchFlowService;
import java.net.URI;
import java.time.Clock;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import static com.tournado.core.matches.MatchTestResources.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MatchStompControllerTest {

    @Mock
    private MatchFlowService matchFlowService;

    private MatchStompController controller;

    @BeforeEach
    void setUp() {
        controller = new MatchStompController(matchFlowService, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void givenAuthenticatedCaptain_markReady_shouldDelegateToMatchFlowService() {
        StompPrincipal principal = new StompPrincipal(buildCaptain1AuthUser());

        controller.markReady(MATCH_ID, new ReadyStompRequest(true), principal);

        verify(matchFlowService).markReady(MATCH_ID, CAPTAIN1_ID);
    }

    @Test
    void givenUnauthenticatedPrincipal_markReady_shouldThrowUnauthorizedException() {
        assertThatThrownBy(() -> controller.markReady(MATCH_ID, new ReadyStompRequest(true), null))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void givenFalseIsReady_markReady_shouldThrowIllegalArgumentException() {
        StompPrincipal principal = new StompPrincipal(buildCaptain1AuthUser());

        assertThatThrownBy(() -> controller.markReady(MATCH_ID, new ReadyStompRequest(false), principal))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void givenAuthenticatedCaptain_banMap_shouldDelegateToMatchFlowService() {
        StompPrincipal principal = new StompPrincipal(buildCaptain1AuthUser());

        controller.banMap(MATCH_ID, new BanMapRequest("Mirage"), principal);

        verify(matchFlowService).banMap(MATCH_ID, CAPTAIN1_ID, "Mirage");
    }

    @Test
    void givenDomainException_handleDomainException_shouldReturnRfc7807ProblemDetail() {
        NotYourBanTurnException ex = new NotYourBanTurnException();
        ProblemDetail expected = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, ex.getMessage());
        expected.setType(URI.create("https://tournado.ua/errors/NOT_YOUR_BAN_TURN"));
        expected.setTitle(HttpStatus.FORBIDDEN.getReasonPhrase());
        expected.setProperty("code", "NOT_YOUR_BAN_TURN");
        expected.setProperty("timestamp", NOW);

        ProblemDetail actual = controller.handleDomainException(ex);

        assertThat(actual).usingRecursiveComparison().isEqualTo(expected);
    }
}

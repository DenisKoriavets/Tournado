package com.tournado.core.integrations.chess;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class HttpChessComClientTest {

    private static final Instant MATCH_STARTED_AT = Instant.parse("2026-11-22T12:00:00Z");

    private MockRestServiceServer server;
    private HttpChessComClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        ChessComProperties properties = new ChessComProperties("https://api.chess.com", "Tournado/1.0", 5);
        Clock fixedClock = Clock.fixed(MATCH_STARTED_AT, ZoneOffset.UTC);
        client = new HttpChessComClient(properties, builder.build(), fixedClock);
    }

    @Test
    void givenArchiveWithCompletedWinBetweenPlayers_findMatchResult_shouldReturnWinnerAndScore() {
        String archiveJson = """
                {
                  "games": [
                    {
                      "url": "https://www.chess.com/game/live/12345678",
                      "end_time": 1795350000,
                      "white": { "username": "AliceKMA", "result": "win" },
                      "black": { "username": "BobKPI", "result": "checkmated" }
                    }
                  ]
                }
                """;
        server.expect(requestTo("https://api.chess.com/pub/player/alicekma/games/2026/11"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(archiveJson, MediaType.APPLICATION_JSON));

        ChessSyncOutcome outcome = client.findMatchResult("AliceKMA", "BobKPI", MATCH_STARTED_AT);

        assertThat(outcome).usingRecursiveComparison().isEqualTo(
                ChessSyncOutcome.finishedWin(
                        "https://www.chess.com/game/live/12345678",
                        "AliceKMA",
                        "BobKPI",
                        new BigDecimal("1.0"),
                        new BigDecimal("0.0"),
                        "AliceKMA"
                )
        );
        server.verify();
    }

    @Test
    void givenArchiveWithDrawBetweenPlayers_findMatchResult_shouldReturnDrawOutcome() {
        String archiveJson = """
                {
                  "games": [
                    {
                      "url": "https://www.chess.com/game/live/88888888",
                      "end_time": 1795350000,
                      "white": { "username": "alicekma", "result": "agreed" },
                      "black": { "username": "bobkpi", "result": "agreed" }
                    }
                  ]
                }
                """;
        server.expect(requestTo("https://api.chess.com/pub/player/alicekma/games/2026/11"))
                .andRespond(withSuccess(archiveJson, MediaType.APPLICATION_JSON));

        ChessSyncOutcome outcome = client.findMatchResult("AliceKMA", "BobKPI", MATCH_STARTED_AT);

        assertThat(outcome).usingRecursiveComparison().isEqualTo(
                ChessSyncOutcome.draw(
                        "https://www.chess.com/game/live/88888888",
                        "alicekma",
                        "bobkpi"
                )
        );
        server.verify();
    }

    @Test
    void givenArchiveWithNoMatchingOr404_findMatchResult_shouldReturnNotFound() {
        server.expect(requestTo("https://api.chess.com/pub/player/alicekma/games/2026/11"))
                .andRespond(withResourceNotFound());
        server.expect(requestTo("https://api.chess.com/pub/player/bobkpi/games/2026/11"))
                .andRespond(withResourceNotFound());

        ChessSyncOutcome outcome = client.findMatchResult("AliceKMA", "BobKPI", MATCH_STARTED_AT);

        assertThat(outcome).usingRecursiveComparison().isEqualTo(ChessSyncOutcome.notFound());
        server.verify();
    }

    @Test
    void givenPrimaryPlayerArchive404AndOpponentHasGame_findMatchResult_shouldFallbackToOpponentArchive() {
        String archiveJson = """
                {
                  "games": [
                    {
                      "url": "https://www.chess.com/game/live/55555555",
                      "end_time": 1795350000,
                      "white": { "username": "AliceKMA", "result": "win" },
                      "black": { "username": "BobKPI", "result": "resigned" }
                    }
                  ]
                }
                """;
        server.expect(requestTo("https://api.chess.com/pub/player/alicekma/games/2026/11"))
                .andRespond(withResourceNotFound());
        server.expect(requestTo("https://api.chess.com/pub/player/bobkpi/games/2026/11"))
                .andRespond(withSuccess(archiveJson, MediaType.APPLICATION_JSON));

        ChessSyncOutcome outcome = client.findMatchResult("AliceKMA", "BobKPI", MATCH_STARTED_AT);

        assertThat(outcome).usingRecursiveComparison().isEqualTo(
                ChessSyncOutcome.finishedWin(
                        "https://www.chess.com/game/live/55555555",
                        "AliceKMA",
                        "BobKPI",
                        new BigDecimal("1.0"),
                        new BigDecimal("0.0"),
                        "AliceKMA"
                )
        );
        server.verify();
    }

    @Test
    void givenChessComServerError_findMatchResult_shouldReturnUnavailable() {
        server.expect(requestTo("https://api.chess.com/pub/player/alicekma/games/2026/11"))
                .andRespond(withServerError());

        ChessSyncOutcome outcome = client.findMatchResult("AliceKMA", "BobKPI", MATCH_STARTED_AT);

        assertThat(outcome).usingRecursiveComparison().isEqualTo(ChessSyncOutcome.unavailable());
        server.verify();
    }
}

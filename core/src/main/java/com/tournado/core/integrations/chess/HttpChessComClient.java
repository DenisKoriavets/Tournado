package com.tournado.core.integrations.chess;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Queries Chess.com Published Data API monthly game archives ({@code /pub/player/{username}/games/YYYY/MM}).
 */
@Component
@EnableConfigurationProperties(ChessComProperties.class)
public class HttpChessComClient implements ChessGameSyncClient {

    private static final Logger LOG = LoggerFactory.getLogger(HttpChessComClient.class);
    private static final Set<String> DRAW_RESULTS = Set.of(
            "agreed", "stalemate", "repetition", "insufficient", "timevsinsufficient", "50move"
    );

    private final RestClient restClient;
    private final String baseUrl;
    private final String userAgent;
    private final Clock clock;

    @Autowired
    public HttpChessComClient(ChessComProperties properties, Clock clock) {
        this(properties, RestClient.builder().requestFactory(createRequestFactory(properties)).build(), clock);
    }

    HttpChessComClient(ChessComProperties properties, RestClient restClient, Clock clock) {
        this.restClient = restClient;
        String configuredBase = properties.baseUrl() == null || properties.baseUrl().isBlank()
                ? "https://api.chess.com"
                : properties.baseUrl();
        this.baseUrl = configuredBase.endsWith("/")
                ? configuredBase.substring(0, configuredBase.length() - 1)
                : configuredBase;
        this.userAgent = properties.userAgent() == null || properties.userAgent().isBlank()
                ? "Tournado/1.0"
                : properties.userAgent();
        this.clock = clock;
    }

    private static SimpleClientHttpRequestFactory createRequestFactory(ChessComProperties properties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        Duration timeout = Duration.ofSeconds(Math.max(1, properties.timeoutSeconds()));
        factory.setConnectTimeout(timeout);
        factory.setReadTimeout(timeout);
        return factory;
    }

    @Override
    public ChessSyncOutcome findMatchResult(String playerOneUsername, String playerTwoUsername, Instant matchStartedAt) {
        if (playerOneUsername == null || playerOneUsername.isBlank()
                || playerTwoUsername == null || playerTwoUsername.isBlank()) {
            return ChessSyncOutcome.notFound();
        }
        String p1 = playerOneUsername.trim().toLowerCase(Locale.ROOT);
        String p2 = playerTwoUsername.trim().toLowerCase(Locale.ROOT);

        Set<YearMonth> months = new LinkedHashSet<>();
        YearMonth nowYm = YearMonth.from(Instant.now(clock).atZone(ZoneOffset.UTC));
        YearMonth startYm = matchStartedAt != null
                ? YearMonth.from(matchStartedAt.atZone(ZoneOffset.UTC))
                : nowYm;
        months.add(nowYm);
        months.add(startYm);

        for (YearMonth ym : months) {
            ChessSyncOutcome outcome = queryMonthArchive(p1, p1, p2, ym, matchStartedAt);
            if (outcome.status() != ChessSyncOutcome.Status.NOT_FOUND) {
                return outcome;
            }
            if (!p1.equals(p2)) {
                ChessSyncOutcome fallbackOutcome = queryMonthArchive(p2, p1, p2, ym, matchStartedAt);
                if (fallbackOutcome.status() != ChessSyncOutcome.Status.NOT_FOUND) {
                    return fallbackOutcome;
                }
            }
        }
        return ChessSyncOutcome.notFound();
    }

    private ChessSyncOutcome queryMonthArchive(
            String archiveOwner,
            String p1,
            String p2,
            YearMonth ym,
            Instant matchStartedAt) {
        String url = baseUrl + String.format(
                "/pub/player/%s/games/%04d/%02d", archiveOwner, ym.getYear(), ym.getMonthValue());
        try {
            ArchiveResponse archive = restClient.get()
                    .uri(url)
                    .header(HttpHeaders.USER_AGENT, userAgent)
                    .retrieve()
                    .body(ArchiveResponse.class);
            if (archive == null || archive.games() == null || archive.games().isEmpty()) {
                return ChessSyncOutcome.notFound();
            }
            return archive.games().stream()
                    .filter(game -> matchesPlayers(game, p1, p2))
                    .filter(game -> matchStartedAt == null || game.endTime() == 0
                            || !Instant.ofEpochSecond(game.endTime()).isBefore(matchStartedAt.minusSeconds(300)))
                    .max(Comparator.comparingLong(ArchiveGame::endTime))
                    .map(this::toOutcome)
                    .orElse(ChessSyncOutcome.notFound());
        } catch (HttpClientErrorException ex) {
            if (ex.getStatusCode().value() == 404) {
                return ChessSyncOutcome.notFound();
            }
            HttpStatusCode status = ex.getStatusCode();
            if (status.is5xxServerError()) {
                return ChessSyncOutcome.unavailable();
            }
            return ChessSyncOutcome.notFound();
        } catch (HttpServerErrorException ex) {
            LOG.warn("Chess.com archive returned server error for {}", url, ex);
            return ChessSyncOutcome.unavailable();
        } catch (RestClientException ex) {
            LOG.warn("Chess.com archive unreachable for {}", url, ex);
            return ChessSyncOutcome.unavailable();
        }
    }

    private boolean matchesPlayers(ArchiveGame game, String p1, String p2) {
        if (game.white() == null || game.black() == null
                || game.white().username() == null || game.black().username() == null) {
            return false;
        }
        String white = game.white().username().toLowerCase(Locale.ROOT);
        String black = game.black().username().toLowerCase(Locale.ROOT);
        return (white.equals(p1) && black.equals(p2)) || (white.equals(p2) && black.equals(p1));
    }

    private ChessSyncOutcome toOutcome(ArchiveGame game) {
        String whiteResult = normalize(game.white().result());
        String blackResult = normalize(game.black().result());
        String whiteUser = game.white().username();
        String blackUser = game.black().username();

        if ("win".equals(whiteResult)) {
            return ChessSyncOutcome.finishedWin(
                    game.url(), whiteUser, blackUser, new BigDecimal("1.0"), new BigDecimal("0.0"), whiteUser);
        }
        if ("win".equals(blackResult)) {
            return ChessSyncOutcome.finishedWin(
                    game.url(), whiteUser, blackUser, new BigDecimal("0.0"), new BigDecimal("1.0"), blackUser);
        }
        if (DRAW_RESULTS.contains(whiteResult) || DRAW_RESULTS.contains(blackResult)) {
            return ChessSyncOutcome.draw(game.url(), whiteUser, blackUser);
        }
        return ChessSyncOutcome.notFound();
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ArchiveResponse(List<ArchiveGame> games) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ArchiveGame(
            String url,
            @JsonProperty("end_time") long endTime,
            ArchiveSide white,
            ArchiveSide black
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ArchiveSide(String username, String result) {
    }
}

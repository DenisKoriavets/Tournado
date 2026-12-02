package com.tournado.core.matches.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tournado.core.bracket.service.BracketUpdateEvent;
import com.tournado.core.common.domain.Discipline;
import com.tournado.core.common.security.AuthenticatedUser;
import com.tournado.core.common.security.JwtProperties;
import com.tournado.core.common.security.JwtTokenService;
import com.tournado.core.matches.api.dto.BanMapRequest;
import com.tournado.core.matches.api.dto.BannedMapResponse;
import com.tournado.core.matches.api.dto.MatchTeamStateResponse;
import com.tournado.core.matches.api.dto.ReadyStompRequest;
import com.tournado.core.matches.domain.MatchStatus;
import com.tournado.core.matches.service.MatchRoomEvent;
import com.tournado.core.support.DbFixtures;
import com.tournado.core.support.IntegrationTestBase;
import com.tournado.core.tournaments.domain.TournamentStatus;
import java.lang.reflect.Type;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import org.springframework.web.socket.sockjs.client.SockJsClient;
import org.springframework.web.socket.sockjs.client.WebSocketTransport;
import org.testcontainers.containers.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.*;

@Tag("integration")
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "tournado.scheduler.enabled=false"
)
class MatchStompIntegrationTest {

    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = IntegrationTestBase.POSTGRES;

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private JwtProperties jwtProperties;

    @Autowired
    private ObjectMapper objectMapper;

    private DbFixtures db;

    @BeforeEach
    void resetDatabase() {
        List<String> tables = jdbcTemplate.queryForList(
                "SELECT tablename FROM pg_tables WHERE schemaname = 'public' AND tablename <> 'flyway_schema_history'",
                String.class
        );
        jdbcTemplate.execute("TRUNCATE TABLE " + String.join(", ", tables) + " CASCADE");
        db = new DbFixtures(jdbcTemplate);
    }

    @Test
    void givenCaptainCookies_sendReadyViaStomp_shouldUpdateDbAndBroadcastRoomUpdates() throws Exception {
        UUID organizer = db.player("Organizer");
        UUID captain1 = db.player("Cap1");
        UUID captain2 = db.player("Cap2");
        UUID team1 = db.team("Alpha", Discipline.CS2, captain1);
        UUID team2 = db.team("Beta", Discipline.CS2, captain2);
        UUID tournament = db.tournament(organizer, Discipline.CS2, 8, "IN_PROGRESS",
                Instant.now().plusSeconds(3600));
        List<String> pool = List.of("de_mirage", "de_inferno", "de_nuke", "de_ancient", "de_anubis", "de_dust2", "de_vertigo");
        for (int i = 0; i < pool.size(); i++) {
            jdbcTemplate.update(
                    "INSERT INTO tournament_map_pool (id, tournament_id, map_name, sort_order) VALUES (?, ?, ?, ?)",
                    UUID.randomUUID(), tournament, pool.get(i), i);
        }
        UUID bracket = db.bracket(tournament, 1);
        UUID match = db.match(tournament, bracket, 1, 1, team1, team2, "READY_CHECK");

        StompSession session1 = connectWithCookie(captain1);
        StompSession session2 = connectWithCookie(captain2);
        try {
            BlockingQueue<MatchRoomEvent> roomEvents = new LinkedBlockingQueue<>();
            session1.subscribe("/topic/matches/" + match + "/room", queueHandler(MatchRoomEvent.class, roomEvents));
            Thread.sleep(150);

            session1.send("/app/matches/" + match + "/ready", new ReadyStompRequest(true));
            MatchRoomEvent firstEvent = roomEvents.poll(5, TimeUnit.SECONDS);

            assertThat(firstEvent)
                    .usingRecursiveComparison()
                    .ignoringFields("readyDeadlineAt", "occurredAt")
                    .isEqualTo(new MatchRoomEvent(
                            match,
                            tournament,
                            MatchStatus.READY_CHECK,
                            Discipline.CS2,
                            null,
                            null,
                            new MatchTeamStateResponse(team1, "Alpha", true),
                            new MatchTeamStateResponse(team2, "Beta", false),
                            null,
                            List.of(),
                            pool,
                            null,
                            false,
                            null,
                            null
                    ));

            session2.send("/app/matches/" + match + "/ready", new ReadyStompRequest(true));
            MatchRoomEvent secondEvent = roomEvents.poll(5, TimeUnit.SECONDS);

            assertThat(secondEvent)
                    .usingRecursiveComparison()
                    .ignoringFields("readyDeadlineAt", "banDeadlineAt", "currentBanTurnTeamId", "occurredAt")
                    .isEqualTo(new MatchRoomEvent(
                            match,
                            tournament,
                            MatchStatus.PICK_BAN,
                            Discipline.CS2,
                            null,
                            null,
                            new MatchTeamStateResponse(team1, "Alpha", true),
                            new MatchTeamStateResponse(team2, "Beta", true),
                            null,
                            List.of(),
                            pool,
                            null,
                            false,
                            null,
                            null
                    ));
            assertThat(secondEvent.currentBanTurnTeamId()).isIn(team1, team2);

            String dbStatus = jdbcTemplate.queryForObject(
                    "SELECT status FROM matches WHERE id = ?", String.class, match);
            assertThat(dbStatus).isEqualTo("PICK_BAN");
        } finally {
            session1.disconnect();
            session2.disconnect();
        }
    }

    @Test
    void givenWrongTurnCaptain_sendBanViaStomp_shouldDeliverNotYourBanTurnErrorToUserQueue() throws Exception {
        UUID organizer = db.player("Organizer");
        UUID captain1 = db.player("Cap1");
        UUID captain2 = db.player("Cap2");
        UUID team1 = db.team("Alpha", Discipline.CS2, captain1);
        UUID team2 = db.team("Beta", Discipline.CS2, captain2);
        UUID tournament = db.tournament(organizer, Discipline.CS2, 8, "IN_PROGRESS",
                Instant.now().plusSeconds(3600));
        List<String> pool = List.of("de_mirage", "de_inferno", "de_nuke", "de_ancient", "de_anubis", "de_dust2", "de_vertigo");
        for (int i = 0; i < pool.size(); i++) {
            jdbcTemplate.update(
                    "INSERT INTO tournament_map_pool (id, tournament_id, map_name, sort_order) VALUES (?, ?, ?, ?)",
                    UUID.randomUUID(), tournament, pool.get(i), i);
        }
        UUID bracket = db.bracket(tournament, 1);
        UUID match = db.match(tournament, bracket, 1, 1, team1, team2, "PICK_BAN");
        jdbcTemplate.update(
                "UPDATE matches SET current_ban_turn_team_id = ?, ban_deadline_at = ? WHERE id = ?",
                team1, java.sql.Timestamp.from(Instant.now().plusSeconds(30)), match);

        StompSession wrongCaptainSession = connectWithCookie(captain2);
        try {
            BlockingQueue<JsonNode> errors = new LinkedBlockingQueue<>();
            wrongCaptainSession.subscribe("/user/queue/errors", queueHandler(JsonNode.class, errors));
            Thread.sleep(150);

            wrongCaptainSession.send("/app/matches/" + match + "/ban", new BanMapRequest("de_mirage"));
            JsonNode errorPayload = errors.poll(5, TimeUnit.SECONDS);

            assertThat(errorPayload).isNotNull();
            assertThat(errorPayload.path("code").asText()).isEqualTo("NOT_YOUR_BAN_TURN");
            assertThat(errorPayload.path("status").asInt()).isEqualTo(403);
        } finally {
            wrongCaptainSession.disconnect();
        }
    }

    @Test
    void givenUnauthenticatedSession_sendReadyViaStomp_shouldDeliverUnauthorizedErrorToUserQueue() throws Exception {
        UUID organizer = db.player("Organizer");
        UUID captain1 = db.player("Cap1");
        UUID captain2 = db.player("Cap2");
        UUID team1 = db.team("Alpha", Discipline.CS2, captain1);
        UUID team2 = db.team("Beta", Discipline.CS2, captain2);
        UUID tournament = db.tournament(organizer, Discipline.CS2, 8, "IN_PROGRESS",
                Instant.now().plusSeconds(3600));
        List<String> pool = List.of("de_mirage", "de_inferno", "de_nuke", "de_ancient", "de_anubis", "de_dust2", "de_vertigo");
        for (int i = 0; i < pool.size(); i++) {
            jdbcTemplate.update(
                    "INSERT INTO tournament_map_pool (id, tournament_id, map_name, sort_order) VALUES (?, ?, ?, ?)",
                    UUID.randomUUID(), tournament, pool.get(i), i);
        }
        UUID bracket = db.bracket(tournament, 1);
        UUID match = db.match(tournament, bracket, 1, 1, team1, team2, "READY_CHECK");

        StompSession anonymousSession = connectAnonymous();
        try {
            BlockingQueue<JsonNode> errors = new LinkedBlockingQueue<>();
            anonymousSession.subscribe("/user/queue/errors", queueHandler(JsonNode.class, errors));
            Thread.sleep(150);

            anonymousSession.send("/app/matches/" + match + "/ready", new ReadyStompRequest(true));
            JsonNode errorPayload = errors.poll(5, TimeUnit.SECONDS);

            assertThat(errorPayload).isNotNull();
            assertThat(errorPayload.path("code").asText()).isEqualTo("AUTH_UNAUTHORIZED");
            assertThat(errorPayload.path("status").asInt()).isEqualTo(401);
        } finally {
            anonymousSession.disconnect();
        }
    }

    @Test
    void givenCaptainsInPickBan_sendFinalBanViaStomp_shouldBroadcastCredentialsAvailability() throws Exception {
        UUID organizer = db.player("Organizer");
        UUID captain1 = db.player("Cap1");
        UUID captain2 = db.player("Cap2");
        UUID team1 = db.team("Alpha", Discipline.CS2, captain1);
        UUID team2 = db.team("Beta", Discipline.CS2, captain2);
        UUID tournament = db.tournament(organizer, Discipline.CS2, 8, "IN_PROGRESS",
                Instant.now().plusSeconds(3600));
        List<String> pool = List.of("de_mirage", "de_inferno", "de_nuke", "de_ancient", "de_anubis", "de_dust2", "de_vertigo");
        for (int i = 0; i < pool.size(); i++) {
            jdbcTemplate.update(
                    "INSERT INTO tournament_map_pool (id, tournament_id, map_name, sort_order) VALUES (?, ?, ?, ?)",
                    UUID.randomUUID(), tournament, pool.get(i), i);
        }
        UUID bracket = db.bracket(tournament, 1);
        UUID match = db.match(tournament, bracket, 1, 1, team1, team2, "PICK_BAN");
        jdbcTemplate.update(
                "UPDATE matches SET current_ban_turn_team_id = ?, ban_deadline_at = ? WHERE id = ?",
                team1, java.sql.Timestamp.from(Instant.now().plusSeconds(30)), match);
        List<String> priorBans = List.of("de_nuke", "de_ancient", "de_anubis", "de_dust2", "de_vertigo");
        for (int i = 0; i < priorBans.size(); i++) {
            jdbcTemplate.update(
                    "INSERT INTO match_bans (id, match_id, team_id, map_name, ban_order) VALUES (?, ?, ?, ?, ?)",
                    UUID.randomUUID(), match, (i % 2 == 0) ? team1 : team2, priorBans.get(i), i + 1);
        }

        StompSession session1 = connectWithBearer(captain1);
        try {
            BlockingQueue<MatchRoomEvent> roomEvents = new LinkedBlockingQueue<>();
            BlockingQueue<JsonNode> errors = new LinkedBlockingQueue<>();
            session1.subscribe("/topic/matches/" + match + "/room", queueHandler(MatchRoomEvent.class, roomEvents));
            session1.subscribe("/user/queue/errors", queueHandler(JsonNode.class, errors));
            Thread.sleep(150);

            session1.send("/app/matches/" + match + "/ban", new BanMapRequest("de_mirage"));
            MatchRoomEvent event = roomEvents.poll(5, TimeUnit.SECONDS);
            JsonNode unexpectedError = errors.poll();

            assertThat(unexpectedError).isNull();
            assertThat(event)
                    .usingRecursiveComparison()
                    .ignoringFields("occurredAt")
                    .isEqualTo(new MatchRoomEvent(
                            match,
                            tournament,
                            MatchStatus.IN_PROGRESS,
                            Discipline.CS2,
                            null,
                            null,
                            new MatchTeamStateResponse(team1, "Alpha", false),
                            new MatchTeamStateResponse(team2, "Beta", false),
                            null,
                            List.of(
                                    new BannedMapResponse("de_nuke", team1, 1),
                                    new BannedMapResponse("de_ancient", team2, 2),
                                    new BannedMapResponse("de_anubis", team1, 3),
                                    new BannedMapResponse("de_dust2", team2, 4),
                                    new BannedMapResponse("de_vertigo", team1, 5),
                                    new BannedMapResponse("de_mirage", team1, 6)
                            ),
                            List.of("de_inferno"),
                            "de_inferno",
                            true,
                            null,
                            null
                    ));
        } finally {
            session1.disconnect();
        }
    }

    @Test
    void givenBracketAndMatches_restLifecycle_shouldBroadcastBracketUpdatesAfterCommit() throws Exception {
        UUID organizer = db.player("Organizer");
        UUID captain1 = db.player("Cap1");
        UUID captain2 = db.player("Cap2");
        UUID captain3 = db.player("Cap3");
        UUID captain4 = db.player("Cap4");
        UUID team1 = db.team("Alpha", Discipline.CS2, captain1);
        UUID team2 = db.team("Beta", Discipline.CS2, captain2);
        UUID team3 = db.team("Gamma", Discipline.CS2, captain3);
        UUID team4 = db.team("Delta", Discipline.CS2, captain4);
        Map<UUID, UUID> captainByTeam = Map.of(
                team1, captain1,
                team2, captain2,
                team3, captain3,
                team4, captain4
        );
        UUID tournament = db.openTournament(organizer, Discipline.CS2, 8);
        db.registration(tournament, team1, "CHECKED_IN");
        db.registration(tournament, team2, "CHECKED_IN");
        db.registration(tournament, team3, "CHECKED_IN");
        db.registration(tournament, team4, "CHECKED_IN");
        jdbcTemplate.update("UPDATE tournaments SET status = 'CHECK_IN_ACTIVE' WHERE id = ?", tournament);

        StompSession viewerSession = connectAnonymous();
        try {
            BlockingQueue<BracketUpdateEvent> bracketEvents = new LinkedBlockingQueue<>();
            viewerSession.subscribe(
                    "/topic/tournaments/" + tournament + "/bracket",
                    queueHandler(BracketUpdateEvent.class, bracketEvents)
            );
            Thread.sleep(150);

            RestTemplate rest = new RestTemplate();
            HttpHeaders orgHeaders = new HttpHeaders();
            orgHeaders.set(HttpHeaders.AUTHORIZATION, bearer(organizer));
            rest.exchange(
                    "http://localhost:" + port + "/api/v1/tournaments/" + tournament + "/generate-bracket",
                    HttpMethod.POST,
                    new HttpEntity<>(orgHeaders),
                    String.class
            );

            BracketUpdateEvent generatedEvent = bracketEvents.poll(5, TimeUnit.SECONDS);
            assertThat(generatedEvent).isNotNull();
            assertThat(generatedEvent.tournamentId()).isEqualTo(tournament);
            assertThat(generatedEvent.status()).isEqualTo(TournamentStatus.IN_PROGRESS);
            assertThat(generatedEvent.rounds()).hasSize(2);

            List<Map<String, Object>> round1Matches = jdbcTemplate.queryForList(
                    "SELECT id, team1_id, team2_id FROM matches WHERE tournament_id = ? AND round_number = 1 ORDER BY match_order",
                    tournament
            );
            for (Map<String, Object> row : round1Matches) {
                submitAgreeingScores(rest, row, captainByTeam);
                BracketUpdateEvent advanceEvent = bracketEvents.poll(5, TimeUnit.SECONDS);
                assertThat(advanceEvent).isNotNull();
                assertThat(advanceEvent.status()).isEqualTo(TournamentStatus.IN_PROGRESS);
            }

            Map<String, Object> finalMatch = jdbcTemplate.queryForMap(
                    "SELECT id, team1_id, team2_id FROM matches WHERE tournament_id = ? AND round_number = 2",
                    tournament
            );
            submitAgreeingScores(rest, finalMatch, captainByTeam);

            BracketUpdateEvent completedEvent = bracketEvents.poll(5, TimeUnit.SECONDS);
            assertThat(completedEvent).isNotNull();
            assertThat(completedEvent.status()).isEqualTo(TournamentStatus.COMPLETED);
        } finally {
            viewerSession.disconnect();
        }
    }

    @Test
    void givenNonOrganizer_subscribeToDashboardOrMatchRoom_shouldRejectSubscription() throws Exception {
        UUID organizer = db.player("Organizer");
        UUID captain1 = db.player("Cap1");
        UUID captain2 = db.player("Cap2");
        UUID outsider = db.player("Outsider");
        UUID team1 = db.team("Alpha", Discipline.CS2, captain1);
        UUID team2 = db.team("Beta", Discipline.CS2, captain2);
        UUID tournament = db.tournament(organizer, Discipline.CS2, 8, "IN_PROGRESS",
                Instant.now().plusSeconds(3600));
        UUID bracket = db.bracket(tournament, 1);
        UUID match = db.match(tournament, bracket, 1, 1, team1, team2, "READY_CHECK");

        CountDownLatch dashboardErrorLatch = new CountDownLatch(1);
        StompSession nonOrganizerSession = connectWithErrorLatch(outsider, dashboardErrorLatch);
        CountDownLatch roomErrorLatch = new CountDownLatch(1);
        StompSession outsiderRoomSession = connectWithErrorLatch(outsider, roomErrorLatch);
        try {
            nonOrganizerSession.subscribe(
                    "/topic/tournaments/" + tournament + "/dashboard",
                    queueHandler(JsonNode.class, new LinkedBlockingQueue<>())
            );
            outsiderRoomSession.subscribe(
                    "/topic/matches/" + match + "/room",
                    queueHandler(MatchRoomEvent.class, new LinkedBlockingQueue<>())
            );

            assertThat(dashboardErrorLatch.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(roomErrorLatch.await(5, TimeUnit.SECONDS)).isTrue();
        } finally {
            if (nonOrganizerSession.isConnected()) {
                nonOrganizerSession.disconnect();
            }
            if (outsiderRoomSession.isConnected()) {
                outsiderRoomSession.disconnect();
            }
        }
    }

    private StompSession connectWithErrorLatch(UUID userId, CountDownLatch errorLatch) throws Exception {
        SockJsClient sockJsClient = new SockJsClient(List.of(new WebSocketTransport(new StandardWebSocketClient())));
        WebSocketStompClient stompClient = new WebSocketStompClient(sockJsClient);
        MappingJackson2MessageConverter converter = new MappingJackson2MessageConverter();
        converter.setObjectMapper(objectMapper);
        stompClient.setMessageConverter(converter);
        StompHeaders connectHeaders = new StompHeaders();
        connectHeaders.add(HttpHeaders.AUTHORIZATION, "Bearer " + jwtFor(userId));
        return stompClient.connectAsync(
                "http://localhost:" + port + "/ws",
                new WebSocketHttpHeaders(),
                connectHeaders,
                new StompSessionHandlerAdapter() {
                    @Override
                    public void handleTransportError(StompSession session, Throwable exception) {
                        errorLatch.countDown();
                    }
                }
        ).get(5, TimeUnit.SECONDS);
    }

    private void submitAgreeingScores(RestTemplate rest, Map<String, Object> matchRow, Map<UUID, UUID> captainByTeam) {
        UUID matchId = (UUID) matchRow.get("id");
        UUID team1Id = (UUID) matchRow.get("team1_id");
        UUID team2Id = (UUID) matchRow.get("team2_id");
        jdbcTemplate.update("UPDATE matches SET status = 'IN_PROGRESS' WHERE id = ?", matchId);

        for (UUID captainId : List.of(captainByTeam.get(team1Id), captainByTeam.get(team2Id))) {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.set(HttpHeaders.AUTHORIZATION, bearer(captainId));
            rest.exchange(
                    "http://localhost:" + port + "/api/v1/matches/" + matchId + "/scores",
                    HttpMethod.POST,
                    new HttpEntity<>(Map.of("team1Score", 13, "team2Score", 8), headers),
                    String.class
            );
        }
    }

    private StompSession connectWithCookie(UUID userId) throws Exception {
        WebSocketHttpHeaders handshakeHeaders = new WebSocketHttpHeaders();
        handshakeHeaders.add(HttpHeaders.COOKIE, jwtProperties.cookieName() + "=" + jwtFor(userId));
        return connect(handshakeHeaders, new StompHeaders());
    }

    private StompSession connectWithBearer(UUID userId) throws Exception {
        StompHeaders connectHeaders = new StompHeaders();
        connectHeaders.add(HttpHeaders.AUTHORIZATION, "Bearer " + jwtFor(userId));
        return connect(new WebSocketHttpHeaders(), connectHeaders);
    }

    private StompSession connectAnonymous() throws Exception {
        return connect(new WebSocketHttpHeaders(), new StompHeaders());
    }

    private StompSession connect(WebSocketHttpHeaders handshakeHeaders, StompHeaders connectHeaders) throws Exception {
        SockJsClient sockJsClient = new SockJsClient(List.of(new WebSocketTransport(new StandardWebSocketClient())));
        WebSocketStompClient stompClient = new WebSocketStompClient(sockJsClient);
        MappingJackson2MessageConverter converter = new MappingJackson2MessageConverter();
        converter.setObjectMapper(objectMapper);
        stompClient.setMessageConverter(converter);
        String url = "http://localhost:" + port + "/ws";
        return stompClient.connectAsync(url, handshakeHeaders, connectHeaders, new StompSessionHandlerAdapter() {})
                .get(5, TimeUnit.SECONDS);
    }

    private String jwtFor(UUID userId) {
        return jwtTokenService.generateToken(new AuthenticatedUser(userId, "User " + userId, null, null));
    }

    private String bearer(UUID userId) {
        return "Bearer " + jwtFor(userId);
    }

    private <T> StompFrameHandler queueHandler(Class<T> type, BlockingQueue<T> queue) {
        return new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return type;
            }

            @Override
            @SuppressWarnings("unchecked")
            public void handleFrame(StompHeaders headers, Object payload) {
                if (payload != null) {
                    queue.add((T) payload);
                }
            }
        };
    }
}

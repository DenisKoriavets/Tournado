# Backend Contracts Completion Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Align `core/` completely with `docs/contracts/` and User Stories (`US-14`..`US-36`) using strict TDD (RED -> GREEN -> REFACTOR), producing one clean commit per block.

**Architecture:** Spring Boot 3.3.5 modular monolith (`ADR-0003`) communicating across modules strictly via public service interfaces and Spring Application Events (`ApplicationEventPublisher` / `@TransactionalEventListener(AFTER_COMMIT)`). All deadlines use injected `Clock` (`Instant` in UTC); integration tests run against real PostgreSQL 16 via Testcontainers (`IntegrationTestBase`).

**Tech Stack:** Java 21, Spring Boot 3.3.5, Spring Data JPA, Flyway, Spring WebSocket (STOMP over SockJS), JUnit 5, AssertJ, Mockito, Testcontainers PostgreSQL 16, Checkstyle.

## Global Constraints

- Follow `AGENTS.md` §3–§4 strictly: `UUID` keys, UTC `TIMESTAMPTZ`, no cross-module repository injection, AssertJ only with `usingRecursiveComparison()`, `givenX_y_shouldZ` test names (never `when` in `y`), static star imports, single blank line between phases, zero phase comments.
- Run `./mvnw.cmd checkstyle:check` cleanly in `core/` (0 violations, max line length 140, no star imports in production code).
- Keep frontend build/types clean when adding `MatchStatus.FORFEIT`.

---

### Task 1 (Block 1): Contracts, Flyway `V7` (`FORFEIT`), Security & Invariant Fixes

**Files:**
- Modify: `docs/contracts/data-schema.md`, `docs/contracts/api-contracts.md`, `docs/contracts/error-format.md`
- Create: `core/src/main/resources/db/migration/V7__add_match_forfeit_status.sql`
- Modify: `core/src/main/java/com/tournado/core/matches/domain/MatchStatus.java`
- Modify: `frontend/src/types/matches.ts`, `frontend/src/components/MatchRoomModal.tsx`
- Modify: `core/src/main/java/com/tournado/core/tournaments/api/TournamentController.java`, `core/src/main/java/com/tournado/core/tournaments/service/TournamentService.java`, `core/src/main/java/com/tournado/core/tournaments/repository/TournamentRepository.java`, `core/src/main/java/com/tournado/core/tournaments/service/RegistrationService.java`, `core/src/main/java/com/tournado/core/tournaments/service/TournamentRosterLockCheckerImpl.java`
- Modify: `core/src/main/java/com/tournado/core/matches/api/dto/MatchRoomResponse.java`, `core/src/main/java/com/tournado/core/matches/service/MatchFlowService.java`, `core/src/main/java/com/tournado/core/matches/exception/*` (`ReadyCheckClosedException` / `BanPhaseCompletedException`)
- Tests: `TournamentControllerTest.java`, `TournamentServiceTest.java`, `TournamentRosterLockCheckerImplTest.java`, `RegistrationServiceTest.java`, `TeamRegistrationIntegrationTest.java`, `MatchFlowServiceTest.java`, `MatchControllerTest.java`

**Checklist (RED -> GREEN -> REFACTOR):**
- [ ] Update `docs/contracts/` (`FORFEIT` in `chk_matches_status`, `TOURNAMENT_NOT_COMPLETED` 409, `CHESS_API_UNAVAILABLE` 502, §9.2 organizer-only export, `ownScoreSubmitted` in `MatchRoomResponse`).
- [ ] Write failing unit + WebMvc + integration tests:
  - `GET /api/v1/tournaments/{id}` returns `cs2ServerConnect` to organizer only and `null` to anonymous/other users.
  - `TournamentRosterLockCheckerImpl` returns `false` when registered tournament is `COMPLETED`.
  - `MatchFlowService.getRoom` denies access (`MatchAccessDeniedException`) to non-participants/non-organizer; allows organizer & roster members; sets `ownScoreSubmitted`.
  - `MatchFlowService.markReady` throws `ReadyCheckClosedException` (409 `READY_CHECK_CLOSED`) when `now > readyDeadlineAt`.
  - `MatchFlowService.banMap` rejects expired `banDeadlineAt` with `ReadyCheckClosedException` / `BanPhaseCompletedException` or error code.
- [ ] Run targeted tests (verify RED).
- [ ] Implement V7 migration, `MatchStatus.FORFEIT` (+ frontend label), tournament `findByIdForUpdate` lock in `RegistrationService`, `cs2ServerConnect` scoping, roster lock status check, `MatchFlowService` room auth + `ownScoreSubmitted` + deadlines + exception handler mapping.
- [ ] Run targeted tests + `checkstyle:check` (verify GREEN) and commit Block 1.

---

### Task 2 (Block 2): Scheduled Lifecycle & Timeout Jobs (`US-15`, `US-17`, `US-18`, `US-24`, `US-25`)

**Files:**
- Modify: `core/src/main/resources/application.yml` (`tournado.scheduler.enabled`, `poll-interval-ms`)
- Modify: `core/src/main/java/com/tournado/core/tournaments/repository/TournamentRepository.java`, `core/src/main/java/com/tournado/core/tournaments/service/TournamentBracketService.java`, `core/src/main/java/com/tournado/core/tournaments/service/TournamentBracketServiceImpl.java`
- Modify: `core/src/main/java/com/tournado/core/bracket/service/BracketService.java`, `core/src/main/java/com/tournado/core/bracket/service/BracketMatchEventListener.java`
- Create: `core/src/main/java/com/tournado/core/bracket/service/TournamentLifecycleScheduler.java`
- Modify: `core/src/main/java/com/tournado/core/matches/repository/MatchRepository.java`
- Create: `core/src/main/java/com/tournado/core/matches/service/MatchTimeoutService.java`, `core/src/main/java/com/tournado/core/matches/service/MatchTimeoutScheduler.java`
- Tests: `TournamentLifecycleSchedulerTest.java`, `MatchTimeoutServiceTest.java`, `TournamentLifecycleIntegrationTest.java`, `MatchTimeoutIntegrationTest.java`

**Checklist (RED -> GREEN -> REFACTOR):**
- [ ] Write failing unit + Testcontainers integration tests for:
  - US-15: `REGISTRATION_OPEN` with `checkInOpensAt <= now < startTimeAt` moves to `CHECK_IN_ACTIVE`.
  - US-17 / US-18: `startTimeAt <= now` locks rosters, excludes `REGISTERED` no-shows, and builds bracket (`IN_PROGRESS`) when `>= 4` checked in; when `< 4`, excludes no-shows safely without throwing.
  - US-24: `READY_CHECK` past `readyDeadlineAt`: 1 ready team wins with `MatchStatus.FORFEIT` and advances to next bracket round (or finishes tournament if final); 0 ready teams closes match as `FORFEIT` (`winnerTeamId = null`) without error.
  - US-25: `PICK_BAN` past `banDeadlineAt` auto-bans a random remaining map, advances turn (+30s) or finishes veto -> `IN_PROGRESS` + credentials.
- [ ] Run targeted tests (verify RED).
- [ ] Implement `TournamentLifecycleScheduler` + `BracketService.generateBracketAutomatically(tournamentId)` + `MatchTimeoutService` + `MatchTimeoutScheduler` + null-winner guard in `BracketMatchEventListener`.
- [ ] Run tests + `checkstyle:check` (verify GREEN) and commit Block 2.

---

### Task 3 (Block 3): Chess.com Sync Integration (`integrations/` + `US-29`)

**Files:**
- Modify: `core/src/main/resources/application.yml` (`tournado.integrations.chess-com.base-url`)
- Create: `core/src/main/java/com/tournado/core/integrations/chess/ChessGameSyncClient.java`, `ChessSyncOutcome.java`, `HttpChessComClient.java`, `ChessComProperties.java`
- Create: `core/src/main/java/com/tournado/core/matches/domain/ChessImportLogEntity.java`, `core/src/main/java/com/tournado/core/matches/repository/ChessImportLogRepository.java`, `core/src/main/java/com/tournado/core/matches/api/dto/ChessSyncResponse.java`, `core/src/main/java/com/tournado/core/matches/exception/ChessApiUnavailableException.java`, `core/src/main/java/com/tournado/core/matches/service/ChessSyncService.java`, `core/src/main/java/com/tournado/core/matches/service/ChessSyncScheduler.java`
- Modify: `core/src/main/java/com/tournado/core/matches/api/MatchController.java` (`POST /api/v1/matches/{matchId}/chess/sync`)
- Tests: `HttpChessComClientTest.java` (`MockRestServiceServer`), `ChessSyncServiceTest.java`, `MatchControllerTest.java`, `ChessSyncIntegrationTest.java`

**Checklist (RED -> GREEN -> REFACTOR):**
- [ ] Write failing tests for:
  - `HttpChessComClient`: parses Chess.com monthly archive JSON (`win`/`resigned`/`agreed`/draw), handles 404/empty as `NOT_FOUND`, 5xx/network as `UNAVAILABLE`.
  - `ChessSyncService` + `POST /chess/sync`: winner imported -> `chess_import_logs` saved, match `COMPLETED`, `MatchCompletedEvent` published; draw (`0.5/0.5`) or not found -> match stays `IN_PROGRESS` (no advance); Chess.com 5xx -> throws `502 CHESS_API_UNAVAILABLE` on manual sync, keeps match open in scheduler; rejects non-participant (`403`) or non-CHESS (`422`).
- [ ] Run targeted tests (verify RED).
- [ ] Implement `integrations/chess` client, `ChessImportLogEntity`, `ChessSyncService`, `ChessSyncScheduler`, controller endpoint, and exception handler mapping.
- [ ] Run tests + `checkstyle:check` (verify GREEN) and commit Block 3.

---

### Task 4 (Block 4): CSV Standings Export (`US-36`) & Finalization Guard (`US-35`)

**Files:**
- Modify: `core/src/main/java/com/tournado/core/common/security/SecurityConfig.java` (`/api/v1/tournaments/*/standings/export` `.authenticated()`)
- Modify: `core/src/main/java/com/tournado/core/bracket/api/BracketController.java`, `core/src/main/java/com/tournado/core/bracket/service/BracketService.java`, `core/src/main/java/com/tournado/core/bracket/exception/TournamentNotCompletedException.java`
- Modify: `core/src/main/java/com/tournado/core/tournaments/service/TournamentParticipantsQueryService.java` (expose active bracket rosters / snapshots cleanly if needed), `TournamentParticipantsQueryServiceImpl.java`
- Tests: `BracketControllerTest.java`, `BracketServiceTest.java`, `StandingsExportIntegrationTest.java`

**Checklist (RED -> GREEN -> REFACTOR):**
- [ ] Write failing tests for:
  - `GET /api/v1/tournaments/{id}/standings/export`: 401 anonymous, 403 non-organizer, 404 unknown tournament, 409 `TOURNAMENT_NOT_COMPLETED` when not `COMPLETED`.
  - Happy path: `200 OK`, `text/csv; charset=utf-8`, UTF-8 BOM `\uFEFF`, `Content-Disposition: attachment`, rows sorted by ascending place (1st, 2nd, semifinalists, eliminated rounds), excluded/no-show teams omitted, Cyrillic team names & locked roster player nicknames preserved without corruption, CSV escaping.
  - US-35 guard: `BracketService` checks no unresolved/disputed matches before completing tournament.
- [ ] Run targeted tests (verify RED).
- [ ] Implement CSV generator + endpoint + security rule + US-35 finalization guard.
- [ ] Run tests + `checkstyle:check` (verify GREEN) and commit Block 4.

---

### Task 5 (Block 5): Real-Time STOMP WebSockets (`/ws`, `/app/...`, `/topic/...`)

**Files:**
- Modify: `core/src/main/java/com/tournado/core/common/config/WebSocketConfig.java` (add STOMP JWT `ChannelInterceptor` + cookie handshake attribute interceptor)
- Create: `core/src/main/java/com/tournado/core/matches/api/MatchStompController.java`, `core/src/main/java/com/tournado/core/matches/service/MatchRoomRealtimeNotifier.java` (and domain events `MatchRoomUpdatedEvent`), `core/src/main/java/com/tournado/core/bracket/service/BracketRealtimeNotifier.java` (and `BracketUpdatedEvent`)
- Modify: `core/src/main/java/com/tournado/core/matches/service/MatchFlowService.java`, `MatchResultService.java`, `MatchTimeoutService.java`, `ChessSyncService.java`, `BracketService.java`
- Tests: `MatchStompIntegrationTest.java` (real `@SpringBootTest(RANDOM_PORT)` + `WebSocketStompClient` over SockJS/WS testing `/app/matches/{id}/ready`, `/app/matches/{id}/ban`, `/topic/matches/{id}/room`, `/topic/tournaments/{id}/bracket`, `/topic/tournaments/{id}/dashboard`, and `/user/queue/errors`), `MatchStompControllerTest.java`

**Checklist (RED -> GREEN -> REFACTOR):**
- [ ] Write failing tests for STOMP auth (cookie/Bearer), `/app/matches/{id}/ready` -> `/topic/matches/{id}/room` broadcast, `/app/matches/{id}/ban` -> `/topic/matches/{id}/room` broadcast, error routing to `/user/queue/errors` (`ProblemDetail`), and bracket/match after-commit broadcasts.
- [ ] Run targeted tests (verify RED).
- [ ] Implement STOMP JWT authentication interceptor, `MatchStompController` (`@MessageMapping` + `@MessageExceptionHandler`), and `AFTER_COMMIT` notifiers.
- [ ] Run full `npm test` (core + frontend + ai), `checkstyle:check`, and frontend `lint + tsc + build`, commit Block 5.

# Backend US-14..US-36 Compliance Completion Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:test-driven-development to implement this plan task-by-task.

**Goal:** Close every remaining User Story and architectural lifecycle edge case in `core/` (`US-14`, `US-17`, `US-18`, `US-24`, `US-29`, `US-35`) using strict TDD without adding uncontracted CRUD endpoints.

**Architecture:** Preserve strict ADR-0003 module isolation: `tournaments` handles deadline-based roster snapshot freezes (`US-14`), `bracket` coordinates `minTeams=2` (`US-17`/`US-18`), double-forfeit cascades (`US-24`), and order-independent tournament completion (`US-35`) via `MatchBracketService`, and `matches` emits Spring domain events (`ChessDrawDetectedEvent`, `ChessSyncUnavailableEvent`) consumed by `disputes` (`US-29`) without reverse dependencies.

**Tech Stack:** Java 21, Spring Boot 3.3, PostgreSQL 16, Flyway, AssertJ, Testcontainers.

## Global Constraints
- Zero cross-module repository injection (`AGENTS.md` §3.5).
- Deterministic UTC time via injected `Clock`.
- `givenX_y_shouldZ` test naming, AssertJ `usingRecursiveComparison()`, single blank line phase separation, no phase comments (`AGENTS.md` §4).
- Zero Checkstyle violations (`core/mvnw.cmd checkstyle:check`).

---

## Tasks

- [ ] **Task 1 (US-14):** Automatic roster snapshot freeze at `registrationDeadlineAt` via `TournamentRepository.findTournamentIdsNeedingRosterFreeze` + `TournamentCheckInLifecycleService.lockDueTournamentRosters`.
- [ ] **Task 2 (US-17, US-18, US-24, US-35):** Lower `MIN_TEAMS_FOR_BRACKET` to `2`; cascade early-round double-forfeit + sibling BYE propagation via `MatchBracketService.completeNextRoundAsBye` / `closeMatchAsDoubleForfeit`; trigger order-independent `US-35` tournament completion when non-final matches close after the Final.
- [ ] **Task 3 (US-29 AC3/AC4):** Surface Chess.com scheduled `DRAW` into `disputes` + `DISPUTE_OPENED` `DashboardEvent` (with valid minimal PNG evidence) and emit `CHESS_SYNC_UNAVAILABLE` `DashboardEvent` on API outages.
- [ ] **Task 4:** Full monorepo verification (`npm test`, `checkstyle:check`, `frontend` lint/typecheck/build) and push update to PR #17.

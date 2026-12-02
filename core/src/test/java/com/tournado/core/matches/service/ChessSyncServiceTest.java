package com.tournado.core.matches.service;

import com.tournado.core.common.domain.Discipline;
import com.tournado.core.integrations.chess.ChessGameSyncClient;
import com.tournado.core.integrations.chess.ChessSyncOutcome;
import com.tournado.core.matches.api.dto.ChessSyncResponse;
import com.tournado.core.matches.domain.ChessImportLogEntity;
import com.tournado.core.matches.domain.MatchEntity;
import com.tournado.core.matches.domain.MatchStatus;
import com.tournado.core.matches.exception.ChessApiUnavailableException;
import com.tournado.core.matches.exception.MatchAccessDeniedException;
import com.tournado.core.matches.exception.ScoreEntryNotAvailableException;
import com.tournado.core.matches.repository.ChessImportLogRepository;
import com.tournado.core.matches.repository.MatchRepository;
import com.tournado.core.teams.service.TeamQueryService;
import com.tournado.core.tournaments.service.TournamentParticipantsQueryService;
import com.tournado.core.tournaments.service.TournamentQueryService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import static com.tournado.core.matches.MatchTestResources.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChessSyncServiceTest {

    @Mock
    private MatchRepository matchRepository;

    @Mock
    private ChessImportLogRepository chessImportLogRepository;

    @Mock
    private MatchResultService matchResultService;

    @Mock
    private ChessGameSyncClient chessGameSyncClient;

    @Mock
    private TeamQueryService teamQueryService;

    @Mock
    private TournamentQueryService tournamentQueryService;

    @Mock
    private TournamentParticipantsQueryService tournamentParticipantsQueryService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private ChessSyncService chessSyncService;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        chessSyncService = new ChessSyncService(
                matchRepository,
                chessImportLogRepository,
                matchResultService,
                chessGameSyncClient,
                teamQueryService,
                tournamentQueryService,
                tournamentParticipantsQueryService,
                eventPublisher,
                fixedClock
        );
    }

    @Test
    void givenCompletedWinOnChessCom_syncMatch_shouldLogImportCompleteMatchAndReturnWinner() {
        MatchEntity match = buildInProgressChessMatchEntity();
        when(matchRepository.findById(MATCH_ID)).thenReturn(Optional.of(match));
        when(matchRepository.findByIdForUpdate(MATCH_ID)).thenReturn(Optional.of(match));
        when(tournamentQueryService.findTournamentById(CHESS_TOURNAMENT_ID))
                .thenReturn(Optional.of(buildChessTournamentResponse()));
        when(teamQueryService.findTeamsByIds(Set.of(TEAM1_ID, TEAM2_ID))).thenReturn(buildChessTeamsById());
        when(chessImportLogRepository.findByMatchId(MATCH_ID)).thenReturn(Optional.empty());
        when(chessGameSyncClient.findMatchResult("alice_chess", "bob_chess", NOW))
                .thenReturn(ChessSyncOutcome.finishedWin(
                        "https://www.chess.com/game/live/12345678",
                        "alice_chess",
                        "bob_chess",
                        new BigDecimal("1.0"),
                        new BigDecimal("0.0"),
                        "alice_chess"
                ));

        ChessSyncResponse response = chessSyncService.syncMatch(MATCH_ID, CAPTAIN1_ID);

        ArgumentCaptor<ChessImportLogEntity> logCaptor = ArgumentCaptor.forClass(ChessImportLogEntity.class);
        verify(chessImportLogRepository).save(logCaptor.capture());
        assertThat(logCaptor.getValue())
                .usingRecursiveComparison()
                .ignoringFields("id")
                .isEqualTo(buildExpectedChessImportLog("https://www.chess.com/game/live/12345678"));
        verify(matchResultService).completeMatch(MATCH_ID, TEAM1_ID, 1, 0);
        assertThat(response).usingRecursiveComparison().isEqualTo(
                new ChessSyncResponse(
                        "https://www.chess.com/game/live/12345678",
                        new BigDecimal("1.0"),
                        new BigDecimal("0.0"),
                        TEAM1_ID,
                        "IMPORTED"
                )
        );
    }

    @Test
    void givenGameNotPlayedYet_syncMatch_shouldKeepInProgressAndReturnPending() {
        MatchEntity match = buildInProgressChessMatchEntity();
        when(matchRepository.findById(MATCH_ID)).thenReturn(Optional.of(match));
        when(tournamentQueryService.findTournamentById(CHESS_TOURNAMENT_ID))
                .thenReturn(Optional.of(buildChessTournamentResponse()));
        when(teamQueryService.findTeamsByIds(Set.of(TEAM1_ID, TEAM2_ID))).thenReturn(buildChessTeamsById());
        when(chessImportLogRepository.findByMatchId(MATCH_ID)).thenReturn(Optional.empty());
        when(chessGameSyncClient.findMatchResult("alice_chess", "bob_chess", NOW))
                .thenReturn(ChessSyncOutcome.notFound());

        ChessSyncResponse response = chessSyncService.syncMatch(MATCH_ID, CAPTAIN1_ID);

        verifyNoInteractions(matchResultService);
        verify(chessImportLogRepository, never()).save(any());
        assertThat(response).usingRecursiveComparison().isEqualTo(
                new ChessSyncResponse(null, null, null, null, "PENDING_RESULT")
        );
    }

    @Test
    void givenDrawOnChessCom_syncMatch_shouldKeepInProgressAndNotAdvanceWinner() {
        MatchEntity match = buildInProgressChessMatchEntity();
        when(matchRepository.findById(MATCH_ID)).thenReturn(Optional.of(match));
        when(tournamentQueryService.findTournamentById(CHESS_TOURNAMENT_ID))
                .thenReturn(Optional.of(buildChessTournamentResponse()));
        when(teamQueryService.findTeamsByIds(Set.of(TEAM1_ID, TEAM2_ID))).thenReturn(buildChessTeamsById());
        when(chessImportLogRepository.findByMatchId(MATCH_ID)).thenReturn(Optional.empty());
        when(chessGameSyncClient.findMatchResult("alice_chess", "bob_chess", NOW))
                .thenReturn(ChessSyncOutcome.draw(
                        "https://www.chess.com/game/live/77777777",
                        "alice_chess",
                        "bob_chess"
                ));

        ChessSyncResponse response = chessSyncService.syncMatch(MATCH_ID, CAPTAIN1_ID);

        verifyNoInteractions(matchResultService);
        assertThat(response).usingRecursiveComparison().isEqualTo(
                new ChessSyncResponse(
                        "https://www.chess.com/game/live/77777777",
                        new BigDecimal("0.5"),
                        new BigDecimal("0.5"),
                        null,
                        "DRAW"
                )
        );
    }

    @Test
    void givenUnavailableChessComApi_syncMatch_shouldThrowChessApiUnavailableException() {
        MatchEntity match = buildInProgressChessMatchEntity();
        when(matchRepository.findById(MATCH_ID)).thenReturn(Optional.of(match));
        when(tournamentQueryService.findTournamentById(CHESS_TOURNAMENT_ID))
                .thenReturn(Optional.of(buildChessTournamentResponse()));
        when(teamQueryService.findTeamsByIds(Set.of(TEAM1_ID, TEAM2_ID))).thenReturn(buildChessTeamsById());
        when(chessImportLogRepository.findByMatchId(MATCH_ID)).thenReturn(Optional.empty());
        when(chessGameSyncClient.findMatchResult("alice_chess", "bob_chess", NOW))
                .thenReturn(ChessSyncOutcome.unavailable());

        assertThatThrownBy(() -> chessSyncService.syncMatch(MATCH_ID, CAPTAIN1_ID))
                .isInstanceOf(ChessApiUnavailableException.class);
        verifyNoInteractions(matchResultService);
    }

    @Test
    void givenNonParticipantNonOrganizer_syncMatch_shouldThrowMatchAccessDeniedException() {
        MatchEntity match = buildInProgressChessMatchEntity();
        when(matchRepository.findById(MATCH_ID)).thenReturn(Optional.of(match));
        when(teamQueryService.findTeamsByIds(Set.of(TEAM1_ID, TEAM2_ID))).thenReturn(buildChessTeamsById());
        when(tournamentParticipantsQueryService.findOrganizerId(CHESS_TOURNAMENT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> chessSyncService.syncMatch(MATCH_ID, OUTSIDER_USER_ID))
                .isInstanceOf(MatchAccessDeniedException.class);
        verifyNoInteractions(chessGameSyncClient, matchResultService);
    }

    @Test
    void givenCs2Match_syncMatch_shouldThrowScoreEntryNotAvailableException() {
        MatchEntity match = buildInProgressCs2MatchEntity();
        when(matchRepository.findById(MATCH_ID)).thenReturn(Optional.of(match));
        when(teamQueryService.findTeamsByIds(Set.of(TEAM1_ID, TEAM2_ID))).thenReturn(buildTeamsById());
        when(tournamentQueryService.findTournamentById(CS2_TOURNAMENT_ID))
                .thenReturn(Optional.of(buildCs2TournamentResponse()));

        assertThatThrownBy(() -> chessSyncService.syncMatch(MATCH_ID, CAPTAIN1_ID))
                .isInstanceOf(ScoreEntryNotAvailableException.class);
        verifyNoInteractions(chessGameSyncClient, matchResultService);
    }

    @Test
    void givenScheduledPollWithUnavailableApi_syncActiveChessMatches_shouldSwallowFailureWithoutDisputing() {
        MatchEntity match = buildInProgressChessMatchEntity();
        when(matchRepository.findByStatus(MatchStatus.IN_PROGRESS)).thenReturn(List.of(match));
        when(tournamentQueryService.findTournamentById(CHESS_TOURNAMENT_ID))
                .thenReturn(Optional.of(buildChessTournamentResponse()));
        when(teamQueryService.findTeamsByIds(Set.of(TEAM1_ID, TEAM2_ID))).thenReturn(buildChessTeamsById());
        when(chessImportLogRepository.findByMatchId(MATCH_ID)).thenReturn(Optional.empty());
        when(chessGameSyncClient.findMatchResult("alice_chess", "bob_chess", NOW))
                .thenReturn(ChessSyncOutcome.unavailable());

        chessSyncService.syncActiveChessMatches();

        verifyNoInteractions(matchResultService);
        verify(eventPublisher).publishEvent(new ChessSyncUnavailableEvent(CHESS_TOURNAMENT_ID, MATCH_ID));
    }

    @Test
    void givenRepeatedScheduledPollsWithUnavailableApi_syncActiveChessMatches_shouldAlertOncePerOutage() {
        MatchEntity match = buildInProgressChessMatchEntity();
        when(matchRepository.findByStatus(MatchStatus.IN_PROGRESS)).thenReturn(List.of(match));
        when(tournamentQueryService.findTournamentById(CHESS_TOURNAMENT_ID))
                .thenReturn(Optional.of(buildChessTournamentResponse()));
        when(teamQueryService.findTeamsByIds(Set.of(TEAM1_ID, TEAM2_ID))).thenReturn(buildChessTeamsById());
        when(chessImportLogRepository.findByMatchId(MATCH_ID)).thenReturn(Optional.empty());
        when(chessGameSyncClient.findMatchResult("alice_chess", "bob_chess", NOW))
                .thenReturn(ChessSyncOutcome.unavailable(), ChessSyncOutcome.unavailable(),
                        ChessSyncOutcome.notFound(), ChessSyncOutcome.unavailable());

        chessSyncService.syncActiveChessMatches();
        chessSyncService.syncActiveChessMatches();
        chessSyncService.syncActiveChessMatches();
        chessSyncService.syncActiveChessMatches();

        verify(eventPublisher, times(2)).publishEvent(new ChessSyncUnavailableEvent(CHESS_TOURNAMENT_ID, MATCH_ID));
    }

    @Test
    void givenScheduledPollWithNonChessAndFailingChessMatch_syncActiveChessMatches_shouldIsolateFailures() {
        MatchEntity cs2Match = buildInProgressCs2MatchEntity();
        MatchEntity chessMatch = buildInProgressChessMatchEntity();
        chessMatch.setId(NEXT_MATCH_ID);
        when(matchRepository.findByStatus(MatchStatus.IN_PROGRESS)).thenReturn(List.of(cs2Match, chessMatch));
        when(tournamentQueryService.findTournamentById(CS2_TOURNAMENT_ID))
                .thenReturn(Optional.of(buildCs2TournamentResponse()));
        when(tournamentQueryService.findTournamentById(CHESS_TOURNAMENT_ID))
                .thenReturn(Optional.of(buildChessTournamentResponse()));
        when(chessImportLogRepository.findByMatchId(NEXT_MATCH_ID)).thenReturn(Optional.empty());
        when(teamQueryService.findTeamsByIds(Set.of(TEAM1_ID, TEAM2_ID))).thenReturn(buildChessTeamsById());
        when(chessGameSyncClient.findMatchResult("alice_chess", "bob_chess", NOW))
                .thenReturn(ChessSyncOutcome.draw("https://www.chess.com/game/live/77777777", "alice_chess", "bob_chess"));
        when(matchRepository.findByIdForUpdate(NEXT_MATCH_ID)).thenReturn(Optional.of(chessMatch));

        chessSyncService.syncActiveChessMatches();

        verify(chessImportLogRepository).save(any(ChessImportLogEntity.class));
        verify(matchResultService).markDisputed(NEXT_MATCH_ID);
        verify(eventPublisher).publishEvent(new ChessDrawDetectedEvent(
                NEXT_MATCH_ID,
                CHESS_TOURNAMENT_ID,
                TEAM1_ID,
                CAPTAIN1_ID,
                "https://www.chess.com/game/live/77777777"
        ));
        verify(matchRepository, never()).findByIdForUpdate(MATCH_ID);
    }
}

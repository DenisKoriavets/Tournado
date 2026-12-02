package com.tournado.core.bracket.service;

import com.tournado.core.matches.service.BracketMatchView;
import com.tournado.core.matches.service.MatchBracketService;
import com.tournado.core.matches.service.MatchCompletedEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class BracketMatchEventListener {

    private final BracketService bracketService;
    private final MatchBracketService matchBracketService;
    private final ApplicationEventPublisher eventPublisher;

    public BracketMatchEventListener(
            BracketService bracketService,
            MatchBracketService matchBracketService,
            ApplicationEventPublisher eventPublisher) {
        this.bracketService = bracketService;
        this.matchBracketService = matchBracketService;
        this.eventPublisher = eventPublisher;
    }

    @EventListener
    public void onMatchCompleted(MatchCompletedEvent event) {
        BracketMatchView match = matchBracketService.findMatchById(event.matchId())
                .orElseThrow(() -> new IllegalStateException(
                        "Completed match not found: '" + event.matchId() + "'."
                ));
        if (event.winnerTeamId() == null) {
            bracketService.handleDoubleForfeit(event.tournamentId(), match.roundNumber(), match.matchOrder());
            return;
        }
        bracketService.advanceWinnerOnMatchCompleted(
                event.tournamentId(),
                match.roundNumber(),
                match.matchOrder(),
                event.winnerTeamId()
        );
    }
}

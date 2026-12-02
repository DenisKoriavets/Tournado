package com.tournado.core.bracket.service;

import com.tournado.core.bracket.exception.BracketAlreadyGeneratedException;
import com.tournado.core.bracket.exception.InsufficientTeamsForBracketException;
import com.tournado.core.tournaments.service.TournamentBracketService;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * US-17 / US-18: automatically closes check-in, excludes no-shows, and generates the Single Elimination
 * bracket when {@code start_time_at} arrives.
 */
@Service
public class BracketLifecycleScheduler {

    private static final Logger LOG = LoggerFactory.getLogger(BracketLifecycleScheduler.class);

    private final TournamentBracketService tournamentBracketService;
    private final BracketService bracketService;
    private final Clock clock;
    private final boolean schedulerEnabled;

    public BracketLifecycleScheduler(
            TournamentBracketService tournamentBracketService,
            BracketService bracketService,
            Clock clock) {
        this(tournamentBracketService, bracketService, clock, true);
    }

    @Autowired
    public BracketLifecycleScheduler(
            TournamentBracketService tournamentBracketService,
            BracketService bracketService,
            Clock clock,
            @Value("${tournado.scheduler.enabled:true}") boolean schedulerEnabled) {
        this.tournamentBracketService = tournamentBracketService;
        this.bracketService = bracketService;
        this.clock = clock;
        this.schedulerEnabled = schedulerEnabled;
    }

    @Scheduled(fixedDelayString = "${tournado.scheduler.poll-interval-ms:5000}")
    public void runScheduledTournamentStarts() {
        if (schedulerEnabled) {
            startDueTournaments();
        }
    }

    public void startDueTournaments() {
        Instant now = Instant.now(clock);
        List<UUID> dueIds = tournamentBracketService.findTournamentIdsDueForStart(now);
        for (UUID tournamentId : dueIds) {
            try {
                bracketService.generateBracketAutomatically(tournamentId);
            } catch (InsufficientTeamsForBracketException ex) {
                LOG.warn("Skipping auto-start for tournament {}: insufficient checked-in teams ({})",
                        tournamentId, ex.getMessage());
            } catch (BracketAlreadyGeneratedException ex) {
                LOG.debug("Bracket already generated concurrently for tournament {}", tournamentId);
            } catch (RuntimeException ex) {
                LOG.warn("Failed scheduled auto-start for tournament {}", tournamentId, ex);
            }
        }
    }
}

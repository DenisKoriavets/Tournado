package com.tournado.core.tournaments.service;

import com.tournado.core.tournaments.domain.TournamentEntity;
import com.tournado.core.tournaments.domain.TournamentStatus;
import com.tournado.core.tournaments.repository.TournamentRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * US-15: opens tournament check-in windows automatically when {@code check_in_opens_at} arrives.
 */
@Service
public class TournamentCheckInLifecycleService {

    private final TournamentRepository tournamentRepository;
    private final Clock clock;
    private final boolean schedulerEnabled;

    public TournamentCheckInLifecycleService(TournamentRepository tournamentRepository, Clock clock) {
        this(tournamentRepository, clock, true);
    }

    @Autowired
    public TournamentCheckInLifecycleService(
            TournamentRepository tournamentRepository,
            Clock clock,
            @Value("${tournado.scheduler.enabled:true}") boolean schedulerEnabled) {
        this.tournamentRepository = tournamentRepository;
        this.clock = clock;
        this.schedulerEnabled = schedulerEnabled;
    }

    @Scheduled(fixedDelayString = "${tournado.scheduler.poll-interval-ms:5000}")
    @Transactional
    public void runScheduledOpenCheckIns() {
        if (schedulerEnabled) {
            openDueCheckIns();
        }
    }

    @Transactional
    public void openDueCheckIns() {
        Instant now = Instant.now(clock);
        List<TournamentEntity> dueTournaments = tournamentRepository
                .findByStatusAndCheckInOpensAtLessThanEqualAndStartTimeAtGreaterThan(
                        TournamentStatus.REGISTRATION_OPEN, now, now);

        for (TournamentEntity candidate : dueTournaments) {
            tournamentRepository.findByIdForUpdate(candidate.getId()).ifPresent(locked -> {
                if (locked.getStatus() == TournamentStatus.REGISTRATION_OPEN
                        && !locked.getCheckInOpensAt().isAfter(now)
                        && locked.getStartTimeAt().isAfter(now)) {
                    locked.setStatus(TournamentStatus.CHECK_IN_ACTIVE);
                    tournamentRepository.save(locked);
                }
            });
        }
    }
}

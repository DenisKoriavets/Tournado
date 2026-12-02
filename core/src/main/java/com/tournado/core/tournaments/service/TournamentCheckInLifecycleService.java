package com.tournado.core.tournaments.service;

import com.tournado.core.tournaments.domain.RegistrationStatus;
import com.tournado.core.tournaments.domain.TournamentEntity;
import com.tournado.core.tournaments.domain.TournamentStatus;
import com.tournado.core.tournaments.repository.TournamentRepository;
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
import org.springframework.transaction.annotation.Transactional;

/**
 * US-14 / US-15: automatically freezes roster snapshots at {@code registration_deadline_at}
 * and opens check-in windows when {@code check_in_opens_at} arrives.
 */
@Service
public class TournamentCheckInLifecycleService {

    private static final Logger LOG = LoggerFactory.getLogger(TournamentCheckInLifecycleService.class);
    private static final List<TournamentStatus> FREEZE_ELIGIBLE_STATUSES = List.of(
            TournamentStatus.REGISTRATION_OPEN,
            TournamentStatus.CHECK_IN_ACTIVE
    );
    private static final List<RegistrationStatus> ACTIVE_REGISTRATION_STATUSES = List.of(
            RegistrationStatus.REGISTERED,
            RegistrationStatus.CHECKED_IN
    );

    private final TournamentRepository tournamentRepository;
    private final RegistrationService registrationService;
    private final Clock clock;
    private final boolean schedulerEnabled;

    public TournamentCheckInLifecycleService(
            TournamentRepository tournamentRepository,
            RegistrationService registrationService,
            Clock clock) {
        this(tournamentRepository, registrationService, clock, true);
    }

    @Autowired
    public TournamentCheckInLifecycleService(
            TournamentRepository tournamentRepository,
            RegistrationService registrationService,
            Clock clock,
            @Value("${tournado.scheduler.enabled:true}") boolean schedulerEnabled) {
        this.tournamentRepository = tournamentRepository;
        this.registrationService = registrationService;
        this.clock = clock;
        this.schedulerEnabled = schedulerEnabled;
    }

    @Scheduled(fixedDelayString = "${tournado.scheduler.poll-interval-ms:5000}")
    public void runScheduledRosterFreeze() {
        if (schedulerEnabled) {
            lockDueTournamentRosters();
        }
    }

    @Scheduled(fixedDelayString = "${tournado.scheduler.poll-interval-ms:5000}")
    @Transactional
    public void runScheduledOpenCheckIns() {
        if (schedulerEnabled) {
            openDueCheckIns();
        }
    }

    public void lockDueTournamentRosters() {
        Instant now = Instant.now(clock);
        List<UUID> tournamentIds = tournamentRepository.findTournamentIdsNeedingRosterFreeze(
                FREEZE_ELIGIBLE_STATUSES,
                ACTIVE_REGISTRATION_STATUSES,
                now
        );
        for (UUID tournamentId : tournamentIds) {
            try {
                registrationService.lockRostersForTournament(tournamentId);
            } catch (RuntimeException ex) {
                LOG.warn("Scheduled roster freeze failed for tournament {}", tournamentId, ex);
            }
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

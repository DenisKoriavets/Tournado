package com.tournado.core.matches.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Triggers Ready Check (US-24) and Map Ban (US-25) timeout enforcement on a fixed polling interval.
 */
@Component
public class MatchTimeoutScheduler {

    private final MatchTimeoutService matchTimeoutService;
    private final boolean schedulerEnabled;

    public MatchTimeoutScheduler(
            MatchTimeoutService matchTimeoutService,
            @Value("${tournado.scheduler.enabled:true}") boolean schedulerEnabled) {
        this.matchTimeoutService = matchTimeoutService;
        this.schedulerEnabled = schedulerEnabled;
    }

    @Scheduled(fixedDelayString = "${tournado.scheduler.poll-interval-ms:5000}")
    public void runScheduledTimeouts() {
        if (!schedulerEnabled) {
            return;
        }
        matchTimeoutService.processExpiredReadyChecks();
        matchTimeoutService.processExpiredBanTurns();
    }
}

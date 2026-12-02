package com.tournado.core.matches.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodically polls active Chess.com matches to import completed game results (US-29).
 */
@Component
public class ChessSyncScheduler {

    private final ChessSyncService chessSyncService;
    private final boolean schedulerEnabled;

    public ChessSyncScheduler(
            ChessSyncService chessSyncService,
            @Value("${tournado.scheduler.enabled:true}") boolean schedulerEnabled) {
        this.chessSyncService = chessSyncService;
        this.schedulerEnabled = schedulerEnabled;
    }

    @Scheduled(fixedDelayString = "${tournado.scheduler.poll-interval-ms:5000}")
    public void runScheduledChessSync() {
        if (!schedulerEnabled) {
            return;
        }
        chessSyncService.syncActiveChessMatches();
    }
}

package com.lan.assignment.common.storage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * Tac vu nen dinh ky don dep tep tam mo coi trong data/tmp cu hon 2 gio.
 */
@Component
@EnableScheduling
public class TmpCleanupScheduler {

    public static final Duration STALE_TEMP_MAX_AGE = Duration.ofHours(2);
    private static final Logger log = LoggerFactory.getLogger(TmpCleanupScheduler.class);

    private final StorageService storageService;

    public TmpCleanupScheduler(StorageService storageService) {
        this.storageService = storageService;
    }

    @Scheduled(fixedDelay = 15, initialDelay = 5, timeUnit = TimeUnit.MINUTES)
    public void scheduledCleanup() {
        try {
            int deleted = cleanupNow();
            if (deleted > 0) {
                log.info("Deleted {} stale temporary upload file(s) older than {}", deleted, STALE_TEMP_MAX_AGE);
            }
        } catch (Exception ex) {
            log.warn("Temporary upload directory cleanup encountered an error", ex);
        }
    }

    public int cleanupNow() {
        return storageService.cleanupStaleTempFiles(STALE_TEMP_MAX_AGE);
    }
}

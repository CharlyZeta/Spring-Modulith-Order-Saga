package com.showcase.ordersystem.infrastructure;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.modulith.events.IncompleteEventPublications;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Recovers event listeners that failed (broker down, circuit open, MongoDB unavailable) without a restart:
 * periodically resubmits publications still incomplete after {@code older-than}.
 * The age threshold keeps it from re-running a listener that is merely still in progress.
 */
@Component
@ConditionalOnProperty(name = "app.events.resubmit.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
@Slf4j
public class IncompletePublicationResubmitter {

    private final IncompleteEventPublications incompletePublications;

    @Value("${app.events.resubmit.older-than:2m}")
    private Duration olderThan;

    @Scheduled(fixedDelayString = "${app.events.resubmit.interval-ms:60000}",
            initialDelayString = "${app.events.resubmit.interval-ms:60000}")
    public void resubmit() {
        log.debug("Resubmitting event publications incomplete for more than {}", olderThan);
        incompletePublications.resubmitIncompletePublicationsOlderThan(olderThan);
    }
}

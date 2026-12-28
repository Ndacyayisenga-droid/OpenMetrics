package com.openmetrics.billing;

import com.openmetrics.Jobs;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Deletes the ids of Stripe webhook events handled more than {@code openmetrics.billing.event-retention} ago (Stripe
 * retries an event for at most three days), every {@code openmetrics.billing.cleanup-interval}, on one instance at a
 * time.
 */
@Component
@OnlyInRoles(Role.WORKER)
class StripeEventCleanup {

    private static final String TASK = "stripe-event-cleanup";

    private static final Logger LOG = LoggerFactory.getLogger(StripeEventCleanup.class);

    private final BillingRepository repository;

    private final BillingProperties properties;

    private final Jobs jobs;

    private final Clock clock;

    StripeEventCleanup(final BillingRepository repository, final BillingProperties properties, final Jobs jobs,
            final Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.jobs = Objects.requireNonNull(jobs, "jobs must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Scheduled(fixedDelayString = "${openmetrics.billing.cleanup-interval:6h}",
            initialDelayString = "${openmetrics.billing.cleanup-interval:6h}")
    void run() {
        jobs.run(TASK, Duration.ofMinutes(5), () -> LOG.info("Deleted {} handled Stripe event ids", deleteOld()));
    }

    /**
     * Deletes the event ids older than the retention.
     *
     * @return how many were deleted
     */
    int deleteOld() {
        return repository.deleteEventsBefore(clock.instant().minus(properties.eventRetention()));
    }
}

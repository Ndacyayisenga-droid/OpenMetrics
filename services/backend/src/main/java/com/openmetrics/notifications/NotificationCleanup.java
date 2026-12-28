package com.openmetrics.notifications;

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
 * Deletes the notifications sent more than {@code openmetrics.notifications.retention} ago, every
 * {@code openmetrics.notifications.cleanup-interval}, on one instance at a time.
 */
@Component
@OnlyInRoles(Role.WORKER)
class NotificationCleanup {

    private static final String TASK = "notification-cleanup";

    private static final Logger LOG = LoggerFactory.getLogger(NotificationCleanup.class);

    private final NotificationRepository repository;

    private final NotificationProperties properties;

    private final Jobs jobs;

    private final Clock clock;

    NotificationCleanup(final NotificationRepository repository, final NotificationProperties properties,
            final Jobs jobs, final Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.jobs = Objects.requireNonNull(jobs, "jobs must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Scheduled(fixedDelayString = "${openmetrics.notifications.cleanup-interval:6h}",
            initialDelayString = "${openmetrics.notifications.cleanup-interval:6h}")
    void run() {
        jobs.run(TASK, Duration.ofMinutes(5), () -> LOG.info("Deleted {} old notifications", deleteOld()));
    }

    /**
     * Deletes the notifications older than the retention.
     *
     * @return how many were deleted
     */
    int deleteOld() {
        return repository.deleteBefore(clock.instant().minus(properties.retention()));
    }
}

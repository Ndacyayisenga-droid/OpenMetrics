package com.openmetrics.privacy;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.jobs.JobQueue;
import com.openmetrics.jobs.JobRequest;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Enqueues the {@link RetentionEnforcement} job once per UTC date. It checks every
 * {@code openmetrics.privacy.retention-scheduling-interval}; the job's key ({@value #KEY_PREFIX} and the date) makes
 * the first check of a date enqueue it and the others find it, on every instance. The job runner gives the run its
 * retries and its record.
 */
@Component
@OnlyInRoles(Role.WORKER)
class RetentionScheduling {

    static final String KEY_PREFIX = "retention-enforcement:";

    private final JobQueue queue;

    private final Clock clock;

    @Autowired
    RetentionScheduling(final JobQueue queue) {
        this(queue, Clock.systemUTC());
    }

    RetentionScheduling(final JobQueue queue, final Clock clock) {
        this.queue = Objects.requireNonNull(queue, "queue must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Scheduled(fixedDelayString = "${openmetrics.privacy.retention-scheduling-interval:1h}",
            initialDelayString = "${openmetrics.privacy.retention-scheduling-initial-delay:5m}")
    void run() {
        schedule();
    }

    /**
     * Enqueues today's (UTC) retention run unless it is enqueued already.
     *
     * @return the run's job id
     */
    UUID schedule() {
        final String date = LocalDate.now(clock).toString();
        return queue.enqueue(JobRequest.of(RetentionEnforcement.TYPE, Map.of("date", date))
                .withKey(KEY_PREFIX + date));
    }
}

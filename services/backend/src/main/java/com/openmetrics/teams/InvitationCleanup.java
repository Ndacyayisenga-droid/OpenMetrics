package com.openmetrics.teams;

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
 * Deletes invitations, with the email addresses they hold, {@code openmetrics.teams.ended-retention} after they were
 * accepted, revoked or expired, every {@code openmetrics.teams.cleanup-interval}, on one instance at a time.
 */
@Component
@OnlyInRoles(Role.WORKER)
class InvitationCleanup {

    private static final String TASK = "invitation-cleanup";

    private static final Logger LOG = LoggerFactory.getLogger(InvitationCleanup.class);

    private final TeamRepository team;

    private final TeamProperties properties;

    private final Jobs jobs;

    private final Clock clock;

    InvitationCleanup(final TeamRepository team, final TeamProperties properties, final Jobs jobs, final Clock clock) {
        this.team = Objects.requireNonNull(team, "team must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.jobs = Objects.requireNonNull(jobs, "jobs must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Scheduled(fixedDelayString = "${openmetrics.teams.cleanup-interval:1h}",
            initialDelayString = "${openmetrics.teams.cleanup-interval:1h}")
    void run() {
        jobs.run(TASK, Duration.ofMinutes(5), () -> LOG.info("Deleted {} ended invitations", deleteEnded()));
    }

    /**
     * Deletes the ended invitations older than the retention.
     *
     * @return how many were deleted
     */
    int deleteEnded() {
        return team.deleteEnded(clock.instant().minus(properties.endedRetention()));
    }
}

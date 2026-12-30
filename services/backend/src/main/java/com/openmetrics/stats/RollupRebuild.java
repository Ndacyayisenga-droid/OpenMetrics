package com.openmetrics.stats;

import com.openmetrics.Jobs;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.jobs.Job;
import com.openmetrics.jobs.JobHandler;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.ToIntFunction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Builds rollup days again after some of their events were hidden by a data deletion (docs/ARCHITECTURE.md section
 * 9.2): the job {@value #TYPE}, enqueued by the Privacy module with the affected local dates
 * ({@code {"days": ["yyyy-mm-dd", ...]}}). Each rollup ({@code events_daily}, {@code sessions},
 * {@code pages_daily}, {@code breakdowns_daily}) builds the days it holds under its own job's lock, so it never runs at the same time as
 * the hourly build. A rollup whose lock is taken, or whose build fails, fails the job, and the job runner retries it;
 * building a day again is harmless. Sessions and the pages of the visits are also built for the day before each
 * date, because a session that starts before midnight counts the events after it.
 */
@Component
@OnlyInRoles(Role.WORKER)
class RollupRebuild implements JobHandler {

    static final String TYPE = "rollup-rebuild";

    /** How long a rebuild holds a rollup's lock if its instance stops; as long as the hourly build. */
    private static final Duration LOCK_AT_MOST_FOR = Duration.ofHours(1);

    private static final Logger LOG = LoggerFactory.getLogger(RollupRebuild.class);

    private final DailyRollup daily;

    private final SessionRollup sessions;

    private final PageRollup pages;

    private final BreakdownRollup breakdowns;

    private final Jobs jobs;

    RollupRebuild(final DailyRollup daily, final SessionRollup sessions, final PageRollup pages,
            final BreakdownRollup breakdowns, final Jobs jobs) {
        this.daily = Objects.requireNonNull(daily, "daily must not be null");
        this.sessions = Objects.requireNonNull(sessions, "sessions must not be null");
        this.pages = Objects.requireNonNull(pages, "pages must not be null");
        this.breakdowns = Objects.requireNonNull(breakdowns, "breakdowns must not be null");
        this.jobs = Objects.requireNonNull(jobs, "jobs must not be null");
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public void handle(final Job job) {
        final List<LocalDate> days = new ArrayList<>();
        for (final JsonNode day : job.payload().path("days")) {
            days.add(LocalDate.parse(day.asString()));
        }
        final List<LocalDate> sessionDays = new ArrayList<>(days);
        days.forEach(day -> sessionDays.add(day.minusDays(1)));
        final int built = rebuild(DailyRollup.JOB, daily::rebuild, days)
                + rebuild(SessionRollup.JOB, sessions::rebuild, sessionDays)
                + rebuild(PageRollup.JOB, pages::rebuild, sessionDays)
                + rebuild(BreakdownRollup.JOB, breakdowns::rebuild, days);
        LOG.info("Rebuilt {} rollup days for {} local dates", built, days.size());
    }

    /** Builds one rollup's days under its job's lock; throws if the lock is taken or the build fails. */
    private int rebuild(final String job, final ToIntFunction<Collection<LocalDate>> rollup,
            final List<LocalDate> days) {
        final AtomicReference<RuntimeException> failure = new AtomicReference<>();
        final int[] built = {0};
        final boolean ran = jobs.run(job, LOCK_AT_MOST_FOR, () -> {
            try {
                built[0] = rollup.applyAsInt(days);
            } catch (final RuntimeException exception) {
                failure.set(exception);
                throw exception;
            }
        });
        if (!ran) {
            throw new IllegalStateException("The job " + job + " is running; the rebuild is retried later");
        }
        if (failure.get() != null) {
            throw failure.get();
        }
        return built[0];
    }
}

package com.openmetrics.exports;

import com.openmetrics.Jobs;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.SchedulePeriods;
import com.openmetrics.audit.Actor;
import com.openmetrics.storage.ObjectStorage;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Turns due export schedules into exports: each run exports the period that ended before its day
 * ({@link SchedulePeriods}) and moves the schedule to its next run. While the organization has
 * {@link ExportsProperties#maxOpenPerOrganization()} open exports, the run waits for the next look. A schedule whose
 * runs were missed (the worker was down) runs once, for the latest period.
 */
@Component
@OnlyInRoles(Role.WORKER)
class ExportScheduling {

    private static final Logger LOG = LoggerFactory.getLogger(ExportScheduling.class);

    private static final String TASK = "export-scheduling";

    private static final int BATCH = 100;

    private final ScheduleRepository schedules;

    private final ExportRepository exports;

    private final ExportQueue queue;

    private final ObjectStorage storage;

    private final Jobs jobs;

    private final ExportsProperties properties;

    private final TransactionTemplate transactions;

    private final Clock clock;

    ExportScheduling(final ScheduleRepository schedules, final ExportRepository exports, final ExportQueue queue,
            final ObjectStorage storage, final Jobs jobs, final ExportsProperties properties,
            final PlatformTransactionManager transactionManager, final Clock clock) {
        this.schedules = Objects.requireNonNull(schedules, "schedules must not be null");
        this.exports = Objects.requireNonNull(exports, "exports must not be null");
        this.queue = Objects.requireNonNull(queue, "queue must not be null");
        this.storage = Objects.requireNonNull(storage, "storage must not be null");
        this.jobs = Objects.requireNonNull(jobs, "jobs must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactionManager,
                "transactionManager must not be null"));
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Scheduled(fixedDelayString = "${openmetrics.exports.schedule-interval:5m}",
            initialDelayString = "${openmetrics.exports.schedule-interval:5m}")
    void run() {
        if (storage.enabled()) {
            jobs.run(TASK, Duration.ofMinutes(5), () -> {
                final int created = runDue();
                if (created > 0) {
                    LOG.info("Created {} scheduled exports", created);
                }
            });
        }
    }

    /**
     * Creates the exports of the due schedules.
     *
     * @return how many exports were created
     */
    int runDue() {
        final Integer created = transactions.execute(status -> {
            final Instant now = clock.instant();
            final List<ScheduleRepository.Due> due = schedules.lockDue(now, BATCH);
            int count = 0;
            for (final ScheduleRepository.Due entry : due) {
                if (runOne(entry.schedule(), ZoneId.of(entry.timezone()), now) != null) {
                    count++;
                }
            }
            return count;
        });
        return created == null ? 0 : created;
    }

    private @Nullable ExportJob runOne(final ExportSchedule schedule, final ZoneId zone, final Instant now) {
        if (exports.lockAndCountOpen(schedule.organizationId()) >= properties.maxOpenPerOrganization()) {
            LOG.info("Export schedule {} waits: its organization has the most open exports", schedule.id());
            return null;
        }
        final SchedulePeriods.Period period = SchedulePeriods.exportedOn(schedule.frequency(),
                LocalDate.ofInstant(now, zone));
        final ExportJob export = queue.queue(Actor.system(), schedule.organizationId(), schedule.siteId(),
                schedule.createdBy(), schedule.dataset(), schedule.format(), schedule.environment(), period.from(),
                period.to(), schedule.id());
        schedules.advance(schedule.id(), SchedulePeriods.nextRun(schedule.frequency(), zone, now), export.id());
        return export;
    }
}

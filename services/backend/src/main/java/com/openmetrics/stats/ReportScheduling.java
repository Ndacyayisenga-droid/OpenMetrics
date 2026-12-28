package com.openmetrics.stats;

import com.openmetrics.Jobs;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.SchedulePeriods;
import com.openmetrics.mail.EmailTemplate;
import com.openmetrics.mail.Language;
import com.openmetrics.mail.Mailer;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import com.openmetrics.sites.trackingkeys.LocationPrecision;
import com.openmetrics.stats.ReportScheduleRepository.Delivery;
import com.openmetrics.stats.ReportScheduleRepository.Due;
import com.openmetrics.stats.ReportScheduleRepository.StoredSchedule;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sends scheduled email reports (feature A18). Each run sends the period that ended before its day
 * ({@link SchedulePeriods}) to the schedule's active recipients and moves the schedule to its next run, at 06:00 in
 * the site's timezone, so daylight-saving changes move the run with the local time. A period is sent once: a schedule
 * whose last sent period is not older (a changed frequency, a repeated run) only moves on. After an outage, a schedule
 * sends once, the latest period. Each schedule runs in its own transaction; one that fails is retried an hour later.
 */
@Component
@OnlyInRoles(Role.WORKER)
class ReportScheduling {

    private static final Logger LOG = LoggerFactory.getLogger(ReportScheduling.class);

    private static final String TASK = "report-scheduling";

    /** The most schedules one look runs; the rest wait for the next. */
    private static final int BATCH = 100;

    /** How long a schedule whose run failed waits before the next try. */
    static final Duration RETRY = Duration.ofHours(1);

    private final ReportScheduleRepository schedules;

    private final ReportDigest digest;

    private final Mailer mailer;

    private final Jobs jobs;

    private final ReportScheduleProperties properties;

    private final TransactionTemplate transactions;

    private final Clock clock;

    @Autowired
    ReportScheduling(final ReportScheduleRepository schedules, final ReportDigest digest, final Mailer mailer,
            final Jobs jobs, final ReportScheduleProperties properties,
            final PlatformTransactionManager transactionManager) {
        this(schedules, digest, mailer, jobs, properties, transactionManager, Clock.systemUTC());
    }

    ReportScheduling(final ReportScheduleRepository schedules, final ReportDigest digest, final Mailer mailer,
            final Jobs jobs, final ReportScheduleProperties properties,
            final PlatformTransactionManager transactionManager, final Clock clock) {
        this.schedules = Objects.requireNonNull(schedules, "schedules must not be null");
        this.digest = Objects.requireNonNull(digest, "digest must not be null");
        this.mailer = Objects.requireNonNull(mailer, "mailer must not be null");
        this.jobs = Objects.requireNonNull(jobs, "jobs must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactionManager,
                "transactionManager must not be null"));
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Scheduled(fixedDelayString = "${openmetrics.reports.schedule-interval:5m}",
            initialDelayString = "${openmetrics.reports.schedule-interval:5m}")
    void run() {
        jobs.run(TASK, Duration.ofMinutes(10), () -> {
            final int sent = runDue();
            if (sent > 0) {
                LOG.info("Queued {} scheduled report emails", sent);
            }
        });
    }

    /**
     * Runs the due schedules, one transaction each.
     *
     * @return how many report emails were queued
     */
    int runDue() {
        final Instant now = clock.instant();
        int sent = 0;
        for (int i = 0; i < BATCH; i++) {
            final AtomicReference<@Nullable StoredSchedule> current = new AtomicReference<>();
            try {
                final Integer queued = transactions.execute(status -> {
                    final List<Due> due = schedules.lockDue(now, 1);
                    if (due.isEmpty()) {
                        return null;
                    }
                    current.set(due.getFirst().schedule());
                    return runOne(due.getFirst(), now);
                });
                if (queued == null) {
                    break;
                }
                sent += queued;
            } catch (final RuntimeException exception) {
                final @Nullable StoredSchedule failed = current.get();
                if (failed == null) {
                    throw exception;
                }
                LOG.warn("Report schedule {} failed and is retried in {}", failed.id(), RETRY, exception);
                transactions.executeWithoutResult(status -> schedules.skip(failed.id(), now.plus(RETRY)));
            }
        }
        return sent;
    }

    private int runOne(final Due due, final Instant now) {
        final StoredSchedule schedule = due.schedule();
        final ZoneId zone = ZoneId.of(due.timezone());
        final SchedulePeriods.Period period = SchedulePeriods.exportedOn(schedule.frequency(),
                LocalDate.ofInstant(now, zone));
        final Instant next = SchedulePeriods.nextRun(schedule.frequency(), zone, now);
        if (schedule.lastPeriodEnd() != null && !period.to().isAfter(schedule.lastPeriodEnd())) {
            schedules.skip(schedule.id(), next);
            return 0;
        }
        final List<Delivery> deliveries = schedules.deliveries(schedule.id(), due.organizationId());
        int queued = 0;
        if (!deliveries.isEmpty() && mailer.enabled()) {
            final ReadableSite site = new ReadableSite(due.organizationId(), schedule.siteId(), due.timezone(),
                    due.reportingCurrency(), due.retentionMonths(),
                    LocationPrecision.fromApiName(due.locationPrecision()));
            // Each recipient's language; the numbers are read once per language the recipients use.
            final Map<Language, Map<String, String>> variables = new EnumMap<>(Language.class);
            for (final Delivery delivery : deliveries) {
                final Language language = delivery.language();
                mailer.send(delivery.email(), EmailTemplate.SCHEDULED_REPORT, language,
                        variables.computeIfAbsent(language, ignored -> Map.of(
                                "site_name", due.siteName(),
                                "report_name", schedule.reportName(),
                                "period", period(period, language),
                                "summary", digest.summary(site, schedule.report(), schedule.frequency(), period,
                                        language),
                                "report_url", properties.link(reportPath(schedule)),
                                "frequency", ReportDigest.every(schedule.frequency(), language))),
                        properties.link("/emails/unsubscribe#token=" + delivery.unsubscribeToken()));
                queued++;
            }
        }
        schedules.advance(schedule.id(), period.to(), queued > 0 ? now : null, next);
        return queued;
    }

    /** The report in the web app: its tab of Reports, and for a custom report the report itself. */
    static String reportPath(final StoredSchedule schedule) {
        final String site = "/reports?site=" + schedule.siteId();
        return schedule.report().standard() != null ? site + "&tab=" + schedule.report().standard()
                : site + "&tab=custom&report=" + schedule.report().reportId();
    }

    /** A period as English emails name it: one day, or its first and last day. */
    static String period(final SchedulePeriods.Period period) {
        return period(period, Language.EN);
    }

    /** A period as emails name it: one day, or its first and last day. */
    static String period(final SchedulePeriods.Period period, final Language language) {
        return period.from().equals(period.to()) ? language.day(period.from())
                : language.day(period.from()) + language.text(" to ", " bis ") + language.day(period.to());
    }
}

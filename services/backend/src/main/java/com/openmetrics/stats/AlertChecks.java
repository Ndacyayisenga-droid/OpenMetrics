package com.openmetrics.stats;

import com.openmetrics.Jobs;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.mail.Language;
import com.openmetrics.notifications.Notice;
import com.openmetrics.notifications.NotificationKind;
import com.openmetrics.notifications.Notifications;
import com.openmetrics.sites.trackingkeys.LocationPrecision;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import com.openmetrics.stats.AlertRuleRepository.Due;
import com.openmetrics.stats.AlertRuleRepository.StoredRule;
import com.openmetrics.stats.AlertRuleRepository.Type;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Checks the alert rules (feature C8) once a day per rule, on the day before in the site's timezone, from
 * {@link #HOUR} o'clock local time, so the day is complete and its numbers are in. Production traffic only.
 *
 * <ul>
 *   <li>A traffic rule compares the day's visitors or pageviews with the daily mean of the seven days before it; it
 *   fires when the day is at least the threshold in percent above (spike) or below (drop) the mean. A mean under
 *   {@link #MIN_BASELINE} is too small to compare, so a new or quiet site does not fire.</li>
 *   <li>A goal rule fires when the goal had fewer conversions than the threshold on the day.</li>
 * </ul>
 *
 * <p>A rule that fires notifies every member of the site's organization (notifications module), once per rule and
 * day. Each rule is checked in its own transaction; one that fails is logged and checked again on the next run.
 */
@Component
@OnlyInRoles(Role.WORKER)
class AlertChecks {

    /** The local hour from which the day before is checked. */
    static final int HOUR = 6;

    /** The smallest daily mean a traffic rule compares with. */
    static final long MIN_BASELINE = 10;

    /** The days of a traffic rule's mean. */
    static final int BASELINE_DAYS = 7;

    /** The most rules one run checks. */
    static final int BATCH = 500;

    private static final String TASK = "alert-checks";

    private static final Logger LOG = LoggerFactory.getLogger(AlertChecks.class);

    private final AlertRuleRepository rules;

    private final StatsRepository stats;

    private final GoalRepository goals;

    private final Notifications notifications;

    private final Jobs jobs;

    private final TransactionTemplate transactions;

    private final Clock clock;

    AlertChecks(final AlertRuleRepository rules, final StatsRepository stats, final GoalRepository goals,
            final Notifications notifications, final Jobs jobs, final PlatformTransactionManager transactionManager,
            final Clock clock) {
        this.rules = Objects.requireNonNull(rules, "rules must not be null");
        this.stats = Objects.requireNonNull(stats, "stats must not be null");
        this.goals = Objects.requireNonNull(goals, "goals must not be null");
        this.notifications = Objects.requireNonNull(notifications, "notifications must not be null");
        this.jobs = Objects.requireNonNull(jobs, "jobs must not be null");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactionManager,
                "transactionManager must not be null"));
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Scheduled(fixedDelayString = "${openmetrics.alerts.check-interval:15m}",
            initialDelayString = "${openmetrics.alerts.check-interval:15m}")
    void run() {
        jobs.run(TASK, Duration.ofMinutes(30), () -> {
            final int fired = checkDue();
            if (fired > 0) {
                LOG.info("{} alert rules fired", fired);
            }
        });
    }

    /**
     * Checks the rules that are due.
     *
     * @return how many fired
     */
    int checkDue() {
        final Instant now = clock.instant();
        int fired = 0;
        for (int i = 0; i < BATCH; i++) {
            final AtomicReference<@Nullable Due> current = new AtomicReference<>();
            try {
                final Boolean result = transactions.execute(status -> {
                    final Optional<Due> due = rules.lockNextDue(now, HOUR);
                    if (due.isEmpty()) {
                        return null;
                    }
                    current.set(due.get());
                    return check(due.get(), now);
                });
                if (result == null) {
                    break;
                }
                if (result) {
                    fired++;
                }
            } catch (final RuntimeException exception) {
                final @Nullable Due failed = current.get();
                if (failed == null) {
                    throw exception;
                }
                LOG.warn("Alert rule {} could not be checked; it is checked again on the next run",
                        failed.rule().id(), exception);
                // Later rules wait for the next run, so a failing rule is not retried in a tight loop.
                break;
            }
        }
        return fired;
    }

    private boolean check(final Due due, final Instant now) {
        final StoredRule rule = due.rule();
        final ZoneId zone = ZoneId.of(due.timezone());
        final LocalDate day = LocalDate.ofInstant(now, zone).minusDays(1);
        final ReadableSite site = new ReadableSite(due.organizationId(), rule.siteId(), due.timezone(),
                due.reportingCurrency(), due.retentionMonths(), LocationPrecision.fromApiName(due.locationPrecision()));
        final Optional<Notice> notice = rule.type() == Type.GOAL_BELOW ? goal(due, site, day, zone)
                : traffic(due, site, day, zone);
        rules.checked(rule.id(), day);
        notice.ifPresent(notifications::sendToMembers);
        return notice.isPresent();
    }

    private Optional<Notice> traffic(final Due due, final ReadableSite site, final LocalDate day,
            final ZoneId zone) {
        final StoredRule rule = due.rule();
        final Metric metric = "pageviews".equals(rule.metric()) ? Metric.PAGEVIEWS : Metric.VISITORS;
        final long value = count(site, new StatsRange(StatsRange.Preset.CUSTOM, day, day, zone), metric, Filters.NONE);
        final long total = count(site, new StatsRange(StatsRange.Preset.CUSTOM, day.minusDays(BASELINE_DAYS),
                day.minusDays(1), zone), metric, Filters.NONE);
        final Optional<Long> change = fired(rule.type(), value, total, rule.threshold());
        if (change.isEmpty()) {
            return Optional.empty();
        }
        final boolean pageviews = metric == Metric.PAGEVIEWS;
        final boolean spike = rule.type() == Type.TRAFFIC_SPIKE;
        final long mean = Math.round(total / (double) BASELINE_DAYS);
        final long percent = Math.abs(change.get());
        return Optional.of(notice(NotificationKind.ALERT_TRAFFIC, due, day, language -> {
            final String date = language.day(day);
            if (language == Language.DE) {
                final String name = pageviews ? "Seitenaufrufe" : "Besucher";
                return Notice.Content.of(
                        due.siteName() + ": " + name + (spike ? " um " + percent + "\u00a0% gestiegen"
                                : " um " + percent + "\u00a0% gesunken") + " am " + date,
                        due.siteName() + " hatte am " + date + " " + language.integer(value) + " " + name
                                + ", bei einem Tagesmittel von " + language.integer(mean) + " in den sieben Tagen "
                                + "davor. Die Regel löst bei " + rule.threshold() + "\u00a0% "
                                + (spike ? "über" : "unter") + " dem Mittel aus.");
            }
            final String name = pageviews ? "pageviews" : "visitors";
            return Notice.Content.of(
                    due.siteName() + ": " + name + (spike ? " up " : " down ") + percent + "% on " + date,
                    due.siteName() + " had " + language.integer(value) + " " + name + " on " + date
                            + ", against a daily mean of " + language.integer(mean)
                            + " in the seven days before. The rule fires at " + rule.threshold() + "% "
                            + (spike ? "above" : "below") + " the mean.");
        }));
    }

    private Optional<Notice> goal(final Due due, final ReadableSite site, final LocalDate day, final ZoneId zone) {
        final StoredRule rule = due.rule();
        final Optional<GoalRepository.StoredGoal> goal = goals.find(rule.siteId(),
                Objects.requireNonNull(rule.goalId()));
        if (goal.isEmpty()) {
            return Optional.empty();
        }
        final boolean visits = goal.get().definition().countBy() == GoalRepository.CountBy.VISITS;
        final long conversions = count(site, new StatsRange(StatsRange.Preset.CUSTOM, day, day, zone),
                visits ? Metric.VISITS : Metric.VISITORS, Filters.NONE.withGoal(goal.get().definition().condition()));
        if (conversions >= rule.threshold()) {
            return Optional.empty();
        }
        final String name = goal.get().definition().name();
        return Optional.of(notice(NotificationKind.ALERT_GOAL, due, day, language -> {
            final String date = language.day(day);
            return Notice.Content.of(
                    language.text(due.siteName() + ": " + name + " below " + rule.threshold() + " on " + date,
                            due.siteName() + ": " + name + " unter " + rule.threshold() + " am " + date),
                    language.text("The goal " + name + " of " + due.siteName() + " had " + conversions
                            + (conversions == 1 ? " conversion" : " conversions") + " on " + date
                            + ", fewer than the " + rule.threshold() + " of its alert rule.",
                            "Das Ziel " + name + " von " + due.siteName() + " hatte am " + date + " "
                            + language.integer(conversions) + (conversions == 1 ? " Conversion" : " Conversions")
                            + ", weniger als die " + rule.threshold() + " seiner Alarmregel."));
        }));
    }

    private long count(final ReadableSite site, final StatsRange range, final Metric metric, final Filters filters) {
        final @Nullable Number value = stats.aggregate(site, ReportDigest.PRODUCTION, range, EnumSet.of(metric),
                filters).get(metric);
        return value == null ? 0 : value.longValue();
    }

    /**
     * Whether a traffic rule fires, and by how much the day differs from the mean.
     *
     * @param type spike or drop
     * @param value the day's count
     * @param baselineTotal the total of the {@link #BASELINE_DAYS} days before
     * @param threshold the threshold in percent
     * @return the change in percent, rounded towards zero, if the rule fires
     */
    static Optional<Long> fired(final Type type, final long value, final long baselineTotal, final int threshold) {
        if (baselineTotal < MIN_BASELINE * BASELINE_DAYS) {
            return Optional.empty();
        }
        // value / (total / days) - 1, in percent, without rounding the mean first.
        final long change = (value * BASELINE_DAYS - baselineTotal) * 100 / baselineTotal;
        final boolean fires = type == Type.TRAFFIC_SPIKE
                ? (value * BASELINE_DAYS - baselineTotal) * 100 >= (long) threshold * baselineTotal
                : (baselineTotal - value * BASELINE_DAYS) * 100 >= (long) threshold * baselineTotal;
        return fires ? Optional.of(change) : Optional.empty();
    }

    private static Notice notice(final NotificationKind kind, final Due due, final LocalDate day,
            final Function<Language, Notice.Content> content) {
        return Notice.localized(kind, due.organizationId(), "/?site=" + due.rule().siteId(),
                "alert:" + due.rule().id() + ":" + day, content);
    }
}

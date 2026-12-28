package com.openmetrics.usage;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.mail.EmailTemplate;
import com.openmetrics.mail.Language;
import com.openmetrics.notifications.Notice;
import com.openmetrics.notifications.NotificationKind;
import com.openmetrics.notifications.Notifications;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Evaluates each organization's billable events of the current billing period against its plan's allowances
 * (docs/ARCHITECTURE.md section 11.3): soft limit, notification, grace period, hard limit. The states are kept in
 * {@code organization_quotas}, one per organization and {@link Scope}; ingest refuses the events of a scope at the hard
 * limit ({@link com.openmetrics.usage.quotas.QuotaLookup}).
 *
 * <p>Below the soft limit ({@link QuotaProperties#softShare()} of the allowance), with no allowance, or without events,
 * a scope is {@link State#NORMAL}. At the soft limit it becomes {@link State#SOFT} and the owners are notified
 * (notifications module). At the allowance the grace period starts ({@link State#GRACE}, notified); events are still
 * accepted. Only a scope that is still at or above the allowance when its grace period has ended becomes
 * {@link State#HARD} (notified again, by email whatever the owners chose), so no
 * event is refused before the owners were told and the dashboard showed the grace period. A new period, or a plan with
 * a larger allowance, takes the scope back at its next evaluation. A state and its notification are written in one
 * transaction.
 */
@Service
@OnlyInRoles({Role.APP, Role.WORKER})
public class Quotas {

    private static final Logger LOG = LoggerFactory.getLogger(Quotas.class);

    /** A quota state ({@code organization_quotas.state}). */
    enum State {
        NORMAL, SOFT, GRACE, HARD;

        String value() {
            return name().toLowerCase(Locale.ROOT);
        }

        static State of(final String value) {
            return valueOf(value.toUpperCase(Locale.ROOT));
        }
    }

    /** The billable events counted against one allowance. */
    enum Scope {

        /** Events of the {@code production} environment. */
        PRODUCTION("production", "production event allowance", "Kontingent für Produktionsereignisse"),

        /** Events of every other environment. */
        NON_PRODUCTION("non_production", "event allowance for other environments",
                "Kontingent für Ereignisse anderer Umgebungen");

        private final String value;

        private final String description;

        private final String germanDescription;

        Scope(final String value, final String description, final String germanDescription) {
            this.value = value;
            this.description = description;
            this.germanDescription = germanDescription;
        }

        /** The allowance as emails name it; in German a neuter noun ("das Kontingent ..."). */
        String description(final Language language) {
            return language.text(description, germanDescription);
        }

        String value() {
            return value;
        }
    }

    /** A stored state. */
    record Stored(LocalDate periodStartsOn, State state, @Nullable Instant softAt,
            @Nullable Instant graceStartedAt, @Nullable Instant graceEndsAt, @Nullable Instant hardAt) {
    }

    /** The state to store, and the email it needs. */
    record Next(State state, @Nullable Instant softAt, @Nullable Instant graceStartedAt,
            @Nullable Instant graceEndsAt, @Nullable Instant hardAt, @Nullable EmailTemplate email) {
    }

    private final JdbcTemplate jdbc;

    private final UsagePeriods periods;

    private final Notifications notifications;

    private final QuotaProperties properties;

    private final TransactionTemplate transactions;

    private final Clock clock;

    Quotas(final JdbcTemplate jdbc, final UsagePeriods periods, final Notifications notifications,
            final QuotaProperties properties, final PlatformTransactionManager transactionManager, final Clock clock) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.periods = Objects.requireNonNull(periods, "periods must not be null");
        this.notifications = Objects.requireNonNull(notifications, "notifications must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.transactions = new TransactionTemplate(
                Objects.requireNonNull(transactionManager, "transactionManager must not be null"));
        // Its own transaction per organization, also when called after another one committed (QuotaRefresh).
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Evaluates every organization with billable events in the current period, or a state other than normal.
     *
     * @param lastClosedDay the last day the ledger has closed
     */
    void evaluateAll(final LocalDate lastClosedDay) {
        final LocalDate start = UsagePeriods.startOf(today());
        final List<UUID> organizations = jdbc.queryForList("""
                SELECT o.id FROM organizations o
                WHERE EXISTS (SELECT 1 FROM usage_daily u WHERE u.organization_id = o.id AND u.day BETWEEN ? AND ?)
                   OR EXISTS (SELECT 1 FROM organization_quotas q WHERE q.organization_id = o.id AND q.state <> 'normal')
                """, UUID.class, Date.valueOf(start), Date.valueOf(lastClosedDay));
        int changed = 0;
        for (final UUID organizationId : organizations) {
            changed += evaluate(organizationId, lastClosedDay);
        }
        LOG.info("Quotas evaluated for {} organizations: {} states changed", organizations.size(), changed);
    }

    /**
     * Evaluates one organization now, for example after its plan changed, so a larger allowance lifts a limit at once.
     *
     * @param organizationId the organization
     * @return how many of its states changed
     */
    public int evaluate(final UUID organizationId) {
        return evaluate(organizationId, UsageMetering.lastClosedDay(clock.instant()));
    }

    private int evaluate(final UUID organizationId, final LocalDate lastClosedDay) {
        return Objects.requireNonNull(transactions.execute(status -> {
            final UsagePeriods.Period period = periods.period(organizationId, today(), lastClosedDay);
            return evaluate(organizationId, period, Scope.PRODUCTION, period.production(), period.productionAllowance())
                    + evaluate(organizationId, period, Scope.NON_PRODUCTION, period.nonProduction(),
                    period.nonProductionAllowance());
        }));
    }

    private int evaluate(final UUID organizationId, final UsagePeriods.Period period, final Scope scope,
            final long events, final @Nullable Long allowance) {
        final @Nullable Stored stored = jdbc.query("""
                SELECT period_starts_on, state, soft_at, grace_started_at, grace_ends_at, hard_at
                FROM organization_quotas WHERE organization_id = ? AND scope = ? FOR UPDATE
                """, (row, number) -> new Stored(row.getObject(1, LocalDate.class), State.of(row.getString(2)),
                instant(row.getTimestamp(3)), instant(row.getTimestamp(4)), instant(row.getTimestamp(5)),
                instant(row.getTimestamp(6))), organizationId, scope.value()).stream().findFirst().orElse(null);
        final @Nullable Stored current = stored != null && stored.periodStartsOn().equals(period.startsOn())
                ? stored : null;
        final Next next = next(current, events, allowance, clock.instant(), properties);
        jdbc.update("""
                INSERT INTO organization_quotas (organization_id, scope, period_starts_on, period_ends_on, state,
                    events, allowance, soft_at, grace_started_at, grace_ends_at, hard_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (organization_id, scope) DO UPDATE SET
                    period_starts_on = excluded.period_starts_on, period_ends_on = excluded.period_ends_on,
                    state = excluded.state, events = excluded.events, allowance = excluded.allowance,
                    soft_at = excluded.soft_at, grace_started_at = excluded.grace_started_at,
                    grace_ends_at = excluded.grace_ends_at, hard_at = excluded.hard_at,
                    updated_at = excluded.updated_at
                """, organizationId, scope.value(), Date.valueOf(period.startsOn()), Date.valueOf(period.endsOn()),
                next.state().value(), events, allowance, timestamp(next.softAt()), timestamp(next.graceStartedAt()),
                timestamp(next.graceEndsAt()), timestamp(next.hardAt()), Timestamp.from(clock.instant()));
        final State before = current == null ? State.NORMAL : current.state();
        if (next.email() != null) {
            notifyOwners(organizationId, period, scope, events, Objects.requireNonNull(allowance), next);
        }
        if (before != next.state()) {
            LOG.info("Quota of organization {} ({}) changed from {} to {}: {} of {} events", organizationId,
                    scope.value(), before.value(), next.state().value(), events, allowance);
            return 1;
        }
        return 0;
    }

    /**
     * The next state of a scope.
     *
     * @param current the stored state of the same period, or null for none (a new period starts as normal)
     * @param events the scope's billable events in the period
     * @param allowance the scope's allowance, or null for no limit
     * @param now the time
     * @param properties the limit policy
     * @return the state to store, with the email to send on a transition
     */
    static Next next(final @Nullable Stored current, final long events, final @Nullable Long allowance,
            final Instant now, final QuotaProperties properties) {
        final State before = current == null ? State.NORMAL : current.state();
        if (allowance == null || events == 0 || events < properties.softShare() * allowance) {
            return new Next(State.NORMAL, null, null, null, null, null);
        }
        final @Nullable Instant softAt = current != null && current.softAt() != null ? current.softAt() : now;
        if (events < allowance) {
            return new Next(State.SOFT, softAt, null, null, null,
                    before == State.NORMAL ? EmailTemplate.QUOTA_SOFT : null);
        }
        if (before == State.NORMAL || before == State.SOFT) {
            return new Next(State.GRACE, softAt, now, now.plus(properties.gracePeriod()), null,
                    EmailTemplate.QUOTA_GRACE);
        }
        final Stored stored = Objects.requireNonNull(current);
        if (before == State.GRACE && now.isBefore(Objects.requireNonNull(stored.graceEndsAt()))) {
            return new Next(State.GRACE, softAt, stored.graceStartedAt(), stored.graceEndsAt(), null, null);
        }
        return new Next(State.HARD, softAt, stored.graceStartedAt(), stored.graceEndsAt(),
                before == State.HARD ? stored.hardAt() : now, before == State.HARD ? null : EmailTemplate.QUOTA_HARD);
    }

    private void notifyOwners(final UUID organizationId, final UsagePeriods.Period period, final Scope scope,
            final long events, final long allowance, final Next next) {
        final @Nullable String stored = jdbc.queryForList("SELECT name FROM organizations WHERE id = ?",
                String.class, organizationId).stream().findFirst().orElse(null);
        final EmailTemplate template = Objects.requireNonNull(next.email());
        final NotificationKind kind = switch (template) {
            case QUOTA_SOFT -> NotificationKind.USAGE_SOFT;
            case QUOTA_GRACE -> NotificationKind.USAGE_GRACE;
            case QUOTA_HARD -> NotificationKind.USAGE_HARD;
            default -> throw new IllegalStateException("Not a quota email: " + template);
        };
        final String percent = Long.toString(allowance == 0 ? 100 : events * 100 / allowance);
        notifications.sendToOwners(Notice.localized(kind, organizationId, "/billing",
                kind.key() + ":" + organizationId + ":" + scope.value() + ":" + period.startsOn() + ":" + allowance,
                language -> content(language, template, stored, scope, events, allowance, percent, period, next))
                .withEmail(template));
    }

    /** A quota notification in a language: its title, text and email variables. */
    private Notice.Content content(final Language language, final EmailTemplate template,
            final @Nullable String storedName, final Scope scope, final long events, final long allowance,
            final String percent, final UsagePeriods.Period period, final Next next) {
        final String name = storedName != null ? storedName
                : language.text("Your organization", "Ihre Organisation");
        final String description = scope.description(language);
        final Map<String, String> variables = new HashMap<>();
        variables.put("organization_name", name);
        variables.put("scope", description);
        variables.put("events", language.integer(events));
        variables.put("allowance", language.integer(allowance));
        variables.put("usage_url", properties.link("/billing"));
        final String title;
        final String body;
        switch (template) {
            case QUOTA_SOFT -> {
                variables.put("percent", percent);
                variables.put("period_ends", language.day(period.endsOn()));
                title = language.text(name + " used " + percent + "% of its " + description,
                        name + " hat " + percent + "\u00a0% vom " + description + " genutzt");
                body = language.text(name + " sent " + variables.get("events") + " of its "
                        + variables.get("allowance") + " events this period, which ends on "
                        + variables.get("period_ends") + ".",
                        name + " hat in diesem Zeitraum " + variables.get("events") + " von "
                        + variables.get("allowance") + " Ereignissen gesendet; er endet am "
                        + variables.get("period_ends") + ".");
            }
            case QUOTA_GRACE -> {
                variables.put("grace_ends", language.time(Objects.requireNonNull(next.graceEndsAt())
                        .atZone(ZoneOffset.UTC)));
                variables.put("period_ends", language.day(period.endsOn()));
                title = language.text(name + " reached its " + description,
                        name + " hat das " + description + " erreicht");
                body = language.text("Events are accepted until " + variables.get("grace_ends")
                        + ". Choose a larger plan to keep counting them after that.",
                        "Ereignisse werden bis " + variables.get("grace_ends") + " angenommen. Wählen Sie einen "
                        + "größeren Tarif, damit sie danach weiter gezählt werden.");
            }
            case QUOTA_HARD -> {
                variables.put("resumes", language.day(period.endsOn().plusDays(1)));
                title = language.text(name + " no longer counts events", name + " zählt keine Ereignisse mehr");
                body = language.text("The grace period of its " + description + " ended, so events are refused until "
                        + variables.get("resumes") + ". Choose a larger plan to count them again.",
                        "Die Kulanzfrist für das " + description + " ist abgelaufen, daher werden Ereignisse bis "
                        + variables.get("resumes") + " abgelehnt. Wählen Sie einen größeren Tarif, um sie wieder "
                        + "zu zählen.");
            }
            default -> throw new IllegalStateException("Not a quota email: " + template);
        }
        return new Notice.Content(title, body, variables);
    }

    /**
     * A scope's state in a period, for the API.
     *
     * @param state the state; normal if none is stored for the period
     * @param graceEndsAt when the grace period ends or ended, in grace and hard
     * @param refusedUntil when events are accepted again, in hard
     */
    record View(State state, @Nullable Instant graceEndsAt, @Nullable Instant refusedUntil) {
    }

    /**
     * The organization's state of a scope in the period that starts on a day.
     *
     * @param organizationId the organization
     * @param scope the scope
     * @param periodStartsOn the period's first day
     * @return its state
     */
    View view(final UUID organizationId, final Scope scope, final LocalDate periodStartsOn) {
        return jdbc.query("""
                SELECT state, grace_ends_at, period_ends_on FROM organization_quotas
                WHERE organization_id = ? AND scope = ? AND period_starts_on = ?
                """, (row, number) -> {
                    final State state = State.of(row.getString(1));
                    final boolean overAllowance = state == State.GRACE || state == State.HARD;
                    return new View(state, overAllowance ? instant(row.getTimestamp(2)) : null,
                            state == State.HARD ? row.getObject(3, LocalDate.class).plusDays(1)
                                    .atStartOfDay(ZoneOffset.UTC).toInstant() : null);
                }, organizationId, scope.value(), Date.valueOf(periodStartsOn)).stream().findFirst()
                .orElse(new View(State.NORMAL, null, null));
    }

    private LocalDate today() {
        return clock.instant().atZone(ZoneOffset.UTC).toLocalDate();
    }

    private static @Nullable Instant instant(final @Nullable Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static @Nullable Timestamp timestamp(final @Nullable Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }
}

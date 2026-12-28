package com.openmetrics.usage;

import com.openmetrics.FieldError;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.api.UsageApi;
import com.openmetrics.api.model.PlanSummary;
import com.openmetrics.api.model.Quota;
import com.openmetrics.api.model.QuotaScope;
import com.openmetrics.api.model.Usage;
import com.openmetrics.api.model.UsageCounts;
import com.openmetrics.api.model.UsageDaysInner;
import com.openmetrics.api.model.UsagePeriod;
import com.openmetrics.api.model.UsageSitesInner;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.organizations.Authorization;
import com.openmetrics.organizations.Membership;
import com.openmetrics.organizations.OrganizationRole;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /api/v1/organizations/{organization_id}/usage} ({@link UsageApi}): billable, duplicate and rejected events
 * per UTC day and per site, from the usage ledger (docs/ARCHITECTURE.md section 11). Viewers and above may read it.
 *
 * <p>Only closed days are included, those {@link UsageMetering} meters ({@link UsageMetering#lastClosedDay}); a day a
 * deletion closed early is left out until it would be closed anyway. Every closed day of the range has an entry, zero
 * if it has no ledger rows. Adjustment rows are included in the sums. The current billing period comes from
 * {@link UsagePeriods}, whatever the range is. {@code GET .../quota} ({@code getQuota}) answers the quota states of the
 * current period ({@link Quotas}).
 */
@RestController
@OnlyInRoles(Role.APP)
class UsageController implements UsageApi {

    /** The longest range, in days. */
    static final int MAX_DAYS = 366;

    private final UserProfiles userProfiles;

    private final Authorization authorization;

    private final UsageLedger ledger;

    private final UsagePeriods periods;

    private final Quotas quotas;

    private final Clock clock;

    @Autowired
    UsageController(final UserProfiles userProfiles, final Authorization authorization, final UsageLedger ledger,
            final UsagePeriods periods, final Quotas quotas) {
        this(userProfiles, authorization, ledger, periods, quotas, Clock.systemUTC());
    }

    UsageController(final UserProfiles userProfiles, final Authorization authorization, final UsageLedger ledger,
            final UsagePeriods periods, final Quotas quotas, final Clock clock) {
        this.quotas = Objects.requireNonNull(quotas, "quotas must not be null");
        this.periods = Objects.requireNonNull(periods, "periods must not be null");
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.authorization = Objects.requireNonNull(authorization, "authorization must not be null");
        this.ledger = Objects.requireNonNull(ledger, "ledger must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public ResponseEntity<Usage> getUsage(final UUID organizationId, final @Nullable LocalDate from,
            final @Nullable LocalDate to) {
        final Membership membership =
                authorization.authorize(userProfiles.current().id(), organizationId, OrganizationRole::canReadSite);
        final LocalDate today = clock.instant().atZone(ZoneOffset.UTC).toLocalDate();
        final LocalDate first = from != null ? from : today.withDayOfMonth(1);
        final LocalDate last = to != null ? to : today;
        if (last.isBefore(first)) {
            throw new ValidationFailedException(
                    new FieldError("#/query/to", "out_of_range", "to must not be before from."));
        }
        if (ChronoUnit.DAYS.between(first, last) >= MAX_DAYS) {
            throw new ValidationFailedException(new FieldError("#/query/to", "out_of_range",
                    "The range must not be longer than " + MAX_DAYS + " days."));
        }
        final LocalDate closed = UsageMetering.lastClosedDay(clock.instant());
        final @Nullable LocalDate through = closed.isBefore(last) ? closed : last;
        final UsagePeriod period = period(periods.period(membership.organizationId(), today, closed));
        if (through.isBefore(first)) {
            return ResponseEntity.ok(usage(membership.organizationId(), first, last, null, List.of(), List.of(),
                    period));
        }
        return ResponseEntity.ok(usage(membership.organizationId(), first, last, through,
                ledger.days(membership.organizationId(), first, through),
                ledger.sites(membership.organizationId(), first, through), period));
    }

    @Override
    public ResponseEntity<Quota> getQuota(final UUID organizationId) {
        final Membership membership =
                authorization.authorize(userProfiles.current().id(), organizationId, OrganizationRole::canReadSite);
        final LocalDate today = clock.instant().atZone(ZoneOffset.UTC).toLocalDate();
        final UsagePeriods.Period period = periods.period(membership.organizationId(), today,
                UsageMetering.lastClosedDay(clock.instant()));
        return ResponseEntity.ok(new Quota(membership.organizationId(), period.startsOn(), period.endsOn(),
                scope(quotas.view(membership.organizationId(), Quotas.Scope.PRODUCTION, period.startsOn()),
                        period.production(), period.productionAllowance()),
                scope(quotas.view(membership.organizationId(), Quotas.Scope.NON_PRODUCTION, period.startsOn()),
                        period.nonProduction(), period.nonProductionAllowance())));
    }

    /** The contract's state of one scope. */
    static QuotaScope scope(final Quotas.View view, final long events, final @Nullable Long allowance) {
        return new QuotaScope(QuotaScope.StateEnum.fromValue(view.state().value()), events, allowance,
                offset(view.graceEndsAt()), offset(view.refusedUntil()));
    }

    private static @Nullable OffsetDateTime offset(final @Nullable Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }

    /**
     * The contract's usage.
     *
     * @param through the last closed day of the range, or null if none is closed yet
     * @param days the days with ledger rows, from {@code from} to {@code through}
     * @param sites the sites with ledger rows in those days, most billable events first
     * @param period the current billing period
     */
    static Usage usage(final UUID organizationId, final LocalDate from, final LocalDate to,
            final @Nullable LocalDate through, final List<UsageLedger.Day> days, final List<UsageLedger.Site> sites,
            final UsagePeriod period) {
        final Map<LocalDate, UsageLedger.Counts> byDay =
                days.stream().collect(Collectors.toMap(UsageLedger.Day::day, UsageLedger.Day::counts));
        final List<UsageDaysInner> entries = new ArrayList<>();
        long billable = 0;
        long duplicates = 0;
        long rejected = 0;
        for (LocalDate day = from; through != null && !day.isAfter(through); day = day.plusDays(1)) {
            final UsageLedger.Counts counts = byDay.getOrDefault(day, new UsageLedger.Counts(0, 0, 0));
            entries.add(new UsageDaysInner(count(counts.billable()), count(counts.duplicates()),
                    count(counts.rejected()), day));
            billable += counts.billable();
            duplicates += counts.duplicates();
            rejected += counts.rejected();
        }
        return new Usage(organizationId, from, to, through,
                new UsageCounts(count(billable), count(duplicates), count(rejected)), entries,
                sites.stream().map(site -> new UsageSitesInner(count(site.counts().billable()),
                        count(site.counts().duplicates()), count(site.counts().rejected()), site.siteId(),
                        site.name())).toList(), period);
    }

    /** The contract's billing period. */
    static UsagePeriod period(final UsagePeriods.Period period) {
        return new UsagePeriod(period.startsOn(), period.endsOn(), period.completeThrough(),
                new PlanSummary(period.plan().id(), period.plan().name()), period.production(),
                period.nonProduction(), period.productionAllowance(), period.nonProductionAllowance(),
                period.productionForecast());
    }

    /** A count as the contract's 64-bit integer: never negative (an adjustment can take a day below zero). */
    private static Long count(final long value) {
        return Math.max(0, value);
    }
}

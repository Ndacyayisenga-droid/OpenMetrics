package com.openmetrics.stats;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.openmetrics.FieldError;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.api.StatsApi;
import com.openmetrics.api.model.AggregateMetric;
import com.openmetrics.api.model.AggregateResults;
import com.openmetrics.api.model.AggregateResultsAverageDailyVisitors;
import com.openmetrics.api.model.AggregateResultsBounceRate;
import com.openmetrics.api.model.AggregateResultsViewsPerVisit;
import com.openmetrics.api.model.AggregateResultsVisitDuration;
import com.openmetrics.api.model.BreakdownRow;
import com.openmetrics.api.model.CountResult;
import com.openmetrics.api.model.Dimension;
import com.openmetrics.api.model.EventRow;
import com.openmetrics.api.model.FunnelStepResult;
import com.openmetrics.api.model.FunnelStepType;
import com.openmetrics.api.model.GoalConversions;
import com.openmetrics.api.model.GoalConversionsCompared;
import com.openmetrics.api.model.GoalCountBy;
import com.openmetrics.api.model.GoalType;
import com.openmetrics.api.model.LiveMinute;
import com.openmetrics.api.model.LivePage;
import com.openmetrics.api.model.LiveSource;
import com.openmetrics.api.model.PageRow;
import com.openmetrics.api.model.PageSort;
import com.openmetrics.api.model.RangePreset;
import com.openmetrics.api.model.ReportDefinition;
import com.openmetrics.api.model.ReportResults;
import com.openmetrics.api.model.ReportingCurrency;
import com.openmetrics.api.model.SharedDashboard;
import com.openmetrics.api.model.SharedRange;
import com.openmetrics.api.model.SharedSection;
import com.openmetrics.api.model.ResolvedRange;
import com.openmetrics.api.model.RevenueCurrencyTotal;
import com.openmetrics.api.model.RevenueDay;
import com.openmetrics.api.model.RevenueRates;
import com.openmetrics.api.model.StatsAggregate;
import com.openmetrics.api.model.StatsAggregateComparison;
import com.openmetrics.api.model.StatsBreakdown;
import com.openmetrics.api.model.StatsConversions;
import com.openmetrics.api.model.StatsConversionsComparison;
import com.openmetrics.api.model.StatsEvents;
import com.openmetrics.api.model.StatsFunnel;
import com.openmetrics.api.model.StatsLive;
import com.openmetrics.api.model.StatsPages;
import com.openmetrics.api.model.StatsRealtime;
import com.openmetrics.api.model.StatsRevenue;
import com.openmetrics.api.model.StatsRevenueComparison;
import com.openmetrics.api.model.StatsTimeseries;
import com.openmetrics.api.model.StatsTimeseriesComparison;
import com.openmetrics.api.model.TimeseriesMetric;
import com.openmetrics.api.model.TimeseriesPoint;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.keys.ApiKeyAuthentication;
import com.openmetrics.keys.AuthenticatedApiKey;
import com.openmetrics.sites.SiteAccess;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Stats API (contracts/openapi.yaml, docs/metrics.md): {@code stats/aggregate} and {@code stats/timeseries} for
 * the dashboard cards and the traffic chart, {@code stats/breakdown} for the breakdown cards, {@code stats/events}
 * for the Events page, {@code stats/pages} for Reports → Engagement, {@code stats/conversions} for the goals,
 * {@code stats/funnels/{funnel_id}} for a funnel, {@code stats/revenue} for revenue in the reporting currency and
 * {@code stats/realtime} for visitors now, {@code stats/live} for the live page.
 *
 * <p>Every request is authorized first ({@link SiteAccess}): a site the user may not read is {@code 404}, and the
 * queries use the site of that answer. A request made with a secret API key ({@code stats:read}, checked by the API
 * keys module before it gets here) may read the sites of the key's organization. The environment is {@code production} unless the request names another the
 * site has; an environment the site does not have is {@code 404}. Results are cached for {@value #CACHE_SECONDS} seconds per site, environment and query.
 */
@RestController
@OnlyInRoles(Role.APP)
class StatsController implements StatsApi {

    static final int CACHE_SECONDS = 10;

    /** The environment of a request that names none; every site has it. */
    private static final String ENVIRONMENT = "production";

    /** The totals of a shared link's {@code traffic} view. */
    private static final Set<Metric> SHARED_TOTALS = Set.copyOf(EnumSet.of(Metric.VISITORS, Metric.VISITS,
            Metric.PAGEVIEWS, Metric.BOUNCE_RATE, Metric.VISIT_DURATION));

    /** The series of a shared link's traffic chart. */
    private static final Set<Metric> SHARED_SERIES = Set.copyOf(EnumSet.of(Metric.VISITORS, Metric.PAGEVIEWS));

    /** The breakdowns of a shared link's views, in the order of {@code SharedDashboard.breakdowns}. */
    private static final Map<SharedSection, List<com.openmetrics.stats.Dimension>> SHARED_DIMENSIONS = Map.of(
            SharedSection.SOURCES, List.of(com.openmetrics.stats.Dimension.CHANNEL,
                    com.openmetrics.stats.Dimension.SOURCE),
            SharedSection.PAGES, List.of(com.openmetrics.stats.Dimension.PAGE),
            SharedSection.LOCATIONS, List.of(com.openmetrics.stats.Dimension.COUNTRY),
            SharedSection.DEVICES, List.of(com.openmetrics.stats.Dimension.DEVICE,
                    com.openmetrics.stats.Dimension.BROWSER, com.openmetrics.stats.Dimension.OS));

    /** The rows of each breakdown of a shared link. */
    static final int SHARED_ROWS = 10;

    /** The window of visitors now. */
    static final Duration REALTIME_WINDOW = Duration.ofMinutes(5);

    /** The minutes of the live activity's minutes, pages and sources, the running minute included. */
    static final int RECENT_MINUTES = 30;

    /** The live activity is cached this long, so that it follows new events within seconds. */
    static final int LIVE_CACHE_SECONDS = 5;

    private record AggregateKey(UUID siteId, String environment, StatsRange range, Set<Metric> metrics,
            Filters filters) {
    }

    private record TimeseriesKey(UUID siteId, String environment, StatsRange range, Interval interval,
            Set<Metric> metrics, Filters filters) {
    }

    private record BreakdownKey(UUID siteId, String environment, StatsRange range,
            com.openmetrics.stats.Dimension dimension, int limit, long offset, Filters filters, boolean visits) {

        BreakdownKey(final UUID siteId, final String environment, final StatsRange range,
                final com.openmetrics.stats.Dimension dimension, final int limit, final long offset,
                final Filters filters) {
            this(siteId, environment, range, dimension, limit, offset, filters, false);
        }
    }

    private record EventsKey(UUID siteId, String environment, StatsRange range, int limit, long offset,
            Filters filters) {
    }

    private record PagesKey(UUID siteId, String environment, StatsRange range, com.openmetrics.stats.PageSort sort,
            int limit, long offset, Filters filters) {
    }

    private record RealtimeKey(UUID siteId, String environment) {
    }

    private record LiveKey(UUID siteId, String environment, Filters filters) {
    }

    private record FunnelKey(UUID siteId, String environment, StatsRange range, List<FunnelRepository.Step> steps,
            Filters filters) {
    }

    private record RevenueKey(UUID siteId, String environment, String reportingCurrency, StatsRange range,
            Filters filters) {
    }

    /** The goals' definitions, in order: their conversions are counted in that order. */
    private record ConversionsKey(UUID siteId, String environment, StatsRange range,
            List<GoalRepository.Definition> goals, Filters filters) {
    }

    private record Realtime(long visitors, Instant asOf) {
    }

    private record Live(long visitors, Instant asOf, List<StatsRepository.LiveMinute> minutes,
            List<StatsRepository.Row> pages, List<StatsRepository.Row> sources) {
    }

    private final UserProfiles userProfiles;

    private final SiteAccess siteAccess;

    private final StatsRepository stats;

    private final GoalRepository goals;

    private final FunnelRepository funnels;

    private final ReportRepository reports;

    private final Clock clock;

    private final Cache<AggregateKey, Map<Metric, @Nullable Number>> totals = cache();

    private final Cache<TimeseriesKey, List<StatsRepository.Point>> series = cache();

    private final Cache<BreakdownKey, StatsRepository.Page<StatsRepository.Row>> breakdowns = cache();

    private final Cache<EventsKey, StatsRepository.Page<StatsRepository.EventRow>> events = cache();

    private final Cache<PagesKey, StatsRepository.Page<StatsRepository.PageRow>> pages = cache();

    private final Cache<RealtimeKey, Realtime> realtime = cache();

    private final Cache<LiveKey, Live> live = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofSeconds(LIVE_CACHE_SECONDS)).maximumSize(10_000).build();

    private final Cache<FunnelKey, List<Long>> funnelVisits = cache();

    private final Cache<RevenueKey, RevenueReport.Report> revenue = cache();

    private final Cache<ConversionsKey, List<Long>> goalConversions = cache();

    @Autowired
    StatsController(final UserProfiles userProfiles, final SiteAccess siteAccess, final StatsRepository stats,
            final GoalRepository goals, final FunnelRepository funnels, final ReportRepository reports) {
        this(userProfiles, siteAccess, stats, goals, funnels, reports, Clock.systemUTC());
    }

    StatsController(final UserProfiles userProfiles, final SiteAccess siteAccess, final StatsRepository stats,
            final GoalRepository goals, final FunnelRepository funnels, final ReportRepository reports,
            final Clock clock) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.siteAccess = Objects.requireNonNull(siteAccess, "siteAccess must not be null");
        this.stats = Objects.requireNonNull(stats, "stats must not be null");
        this.goals = Objects.requireNonNull(goals, "goals must not be null");
        this.funnels = Objects.requireNonNull(funnels, "funnels must not be null");
        this.reports = Objects.requireNonNull(reports, "reports must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Authorizes reading the site: with a secret API key ({@code stats:read}), a site of the key's organization; with
     * a user's access token, a site the user may read.
     */
    private ReadableSite readable(final UUID siteId) {
        final Optional<AuthenticatedApiKey> apiKey = ApiKeyAuthentication.current();
        return apiKey.isPresent()
                ? siteAccess.readableInOrganization(apiKey.get().organizationId(), siteId)
                : siteAccess.readable(userProfiles.current().id(), siteId);
    }

    private static <K, V> Cache<K, V> cache() {
        return Caffeine.newBuilder().expireAfterWrite(Duration.ofSeconds(CACHE_SECONDS)).maximumSize(10_000).build();
    }

    @Override
    public ResponseEntity<StatsAggregate> getStatsAggregate(final UUID siteId, final @Nullable String environment,
            final RangePreset range, final @Nullable LocalDate from, final @Nullable LocalDate to,
            final @Nullable List<String> filter, final @Nullable String compare, final @Nullable LocalDate compareFrom,
            final @Nullable LocalDate compareTo, final @Nullable Set<AggregateMetric> metrics) {
        final ReadableSite site = readable(siteId);
        final String name = environment(site, environment);
        final StatsRange resolved = range(site, range, from, to);
        final @Nullable StatsRange comparison = comparison(site, resolved, compare, compareFrom, compareTo);
        final Filters filters = Filters.parse(filter);
        final Set<Metric> asked = metrics(metrics, AggregateMetric::getValue, Metric.AGGREGATE);
        return ResponseEntity.ok(aggregate(site, name, resolved, comparison, asked, filters));
    }

    private StatsAggregate aggregate(final ReadableSite site, final String name, final StatsRange resolved,
            final @Nullable StatsRange comparison, final Set<Metric> asked, final Filters filters) {
        return new StatsAggregate(site.siteId(), name, resolved(resolved),
                results(totals(site, name, resolved, asked, filters), asked),
                comparison == null ? null : new StatsAggregateComparison(resolved(comparison),
                        results(totals(site, name, comparison, asked, filters), asked)));
    }

    /**
     * The numbers of a shared link's views (feature A19; {@code viewSharedDashboard}) for a range of the site's
     * production environment, through the same methods and cache as the Stats API: the totals with the previous
     * period and the traffic over time for {@code traffic}, the top 10 rows of the breakdowns of the other views, and
     * the goals' conversions for {@code goals}. Nothing else of the site is read.
     *
     * @param opened the link, opened with its token (and password)
     * @param range the range asked for
     * @return the numbers
     */
    SharedDashboard shared(final SharedLinks.Opened opened, final SharedRange range) {
        final ReadableSite site = opened.site();
        final StatsRange resolved = StatsRange.resolve(range.getValue(), null, null, ZoneId.of(site.timezone()),
                retention(site), clock);
        final Set<SharedSection> sections = SharingController.sections(opened.link());
        @Nullable StatsAggregate aggregate = null;
        @Nullable StatsTimeseries timeseries = null;
        if (sections.contains(SharedSection.TRAFFIC)) {
            @Nullable StatsRange previous;
            try {
                previous = comparison(site, resolved, "previous_period", null, null);
            } catch (final ValidationFailedException exception) {
                // The previous period lies before the site's retention period: no comparison.
                previous = null;
            }
            aggregate = aggregate(site, ENVIRONMENT, resolved, previous, SHARED_TOTALS, Filters.NONE);
            timeseries = timeseries(site, ENVIRONMENT, resolved, null,
                    resolved.days() == 1 ? Interval.HOUR : Interval.DAY, SHARED_SERIES, Filters.NONE);
        }
        final List<StatsBreakdown> rows = new ArrayList<>();
        for (final SharedSection section : SharedSection.values()) {
            if (sections.contains(section)) {
                for (final com.openmetrics.stats.Dimension dimension : SHARED_DIMENSIONS.getOrDefault(section,
                        List.of())) {
                    rows.add(breakdown(site, ENVIRONMENT, resolved, dimension, SHARED_ROWS, 0, Filters.NONE));
                }
            }
        }
        final @Nullable StatsConversions conversions = sections.contains(SharedSection.GOALS)
                ? conversions(site, ENVIRONMENT, resolved, null, Filters.NONE) : null;
        final @Nullable Instant grantExpiresAt = opened.grantExpiresAt();
        return new SharedDashboard(opened.siteName(), sections, resolved(resolved), opened.grant(),
                grantExpiresAt == null ? null : grantExpiresAt.atOffset(ZoneOffset.UTC), aggregate, timeseries, rows,
                conversions);
    }

    /**
     * The numbers staff see with a customer's consent ({@link SupportStats}): the production totals of a range and
     * the top 10 rows of the main breakdowns, through the same methods and cache as the Stats API.
     *
     * @param site the site, of the organization that granted access
     * @param range the range preset
     * @return the numbers
     */
    SupportStats.Overview support(final ReadableSite site, final String range) {
        final StatsRange resolved = StatsRange.resolve(range, null, null, ZoneId.of(site.timezone()),
                retention(site), clock);
        final Map<Metric, @Nullable Number> values = totals(site, ENVIRONMENT, resolved, SHARED_TOTALS,
                Filters.NONE);
        final List<SupportStats.Breakdown> rows = new ArrayList<>();
        for (final com.openmetrics.stats.Dimension dimension : SupportStats.DIMENSIONS) {
            final StatsRepository.Page<StatsRepository.Row> page = breakdowns.get(
                    new BreakdownKey(site.siteId(), ENVIRONMENT, resolved, dimension, SHARED_ROWS, 0, Filters.NONE),
                    key -> stats.breakdown(site, ENVIRONMENT, resolved, dimension, SHARED_ROWS, 0, Filters.NONE));
            rows.add(new SupportStats.Breakdown(dimension.apiName(), page.rows().stream()
                    .map(row -> new SupportStats.Row(row.value() == null ? "" : row.value(), row.visitors(),
                            row.pageviews()))
                    .toList()));
        }
        return new SupportStats.Overview(resolved.from(), resolved.to(), number(values.get(Metric.VISITORS)),
                number(values.get(Metric.VISITS)), number(values.get(Metric.PAGEVIEWS)),
                (BigDecimal) values.get(Metric.BOUNCE_RATE), integer(values.get(Metric.VISIT_DURATION)), rows);
    }

    @Override
    public ResponseEntity<StatsConversions> getStatsConversions(final UUID siteId, final @Nullable String environment,
            final RangePreset range, final @Nullable LocalDate from, final @Nullable LocalDate to,
            final @Nullable List<String> filter, final @Nullable String compare, final @Nullable LocalDate compareFrom,
            final @Nullable LocalDate compareTo) {
        final ReadableSite site = readable(siteId);
        final String name = environment(site, environment);
        final StatsRange resolved = range(site, range, from, to);
        final @Nullable StatsRange comparison = comparison(site, resolved, compare, compareFrom, compareTo);
        return ResponseEntity.ok(conversions(site, name, resolved, comparison, Filters.parse(filter)));
    }

    private StatsConversions conversions(final ReadableSite site, final String name, final StatsRange resolved,
            final @Nullable StatsRange comparison, final Filters filters) {
        final List<GoalRepository.StoredGoal> stored = goals.list(site.siteId());
        final List<Counted> counted = goalConversions(site, name, resolved, stored, filters);
        final List<GoalConversions> conversions = new ArrayList<>();
        for (int i = 0; i < stored.size(); i++) {
            final GoalRepository.StoredGoal goal = stored.get(i);
            final Counted count = counted.get(i);
            conversions.add(new GoalConversions(goal.id(), goal.definition().name(),
                    GoalType.fromValue(goal.definition().type().apiName()),
                    GoalCountBy.fromValue(goal.definition().countBy().apiName()), count.conversions(),
                    count.total(), conversionRate(count.conversions(), count.total()),
                    goalRevenue(site, name, resolved, goal, filters)));
        }
        final ReportingCurrency currency = ReportingCurrency.fromValue(site.reportingCurrency());
        if (comparison == null) {
            return new StatsConversions(site.siteId(), name, resolved(resolved), currency, conversions, null);
        }
        final List<Counted> before = goalConversions(site, name, comparison, stored, filters);
        final List<GoalConversionsCompared> compared = new ArrayList<>();
        for (int i = 0; i < stored.size(); i++) {
            final Counted count = before.get(i);
            compared.add(new GoalConversionsCompared(stored.get(i).id(), count.conversions(), count.total(),
                    conversionRate(count.conversions(), count.total()),
                    goalRevenue(site, name, comparison, stored.get(i), filters)));
        }
        return new StatsConversions(site.siteId(), name, resolved(resolved), currency, conversions,
                new StatsConversionsComparison(resolved(comparison), compared));
    }

    /**
     * A revenue goal's revenue in a range: the gross revenue, in the reporting currency, of the events that match the
     * filters and the goal, as the revenue report converts it; {@code null} for other goals.
     */
    private @Nullable String goalRevenue(final ReadableSite site, final String name, final StatsRange range,
            final GoalRepository.StoredGoal goal, final Filters filters) {
        if (goal.definition().type() != GoalRepository.Type.REVENUE) {
            return null;
        }
        return amount(revenueReport(site, name, range, filters.withGoal(goal.definition().condition())).total()
                .gross());
    }

    /** A goal's conversions and their total: visits or visitors, as the goal counts. */
    private record Counted(long conversions, long total) {
    }

    /**
     * The goals' conversions and their totals in a range, in the goals' order: one query for the goals counted by
     * visits and one for those counted by visitors, and the range's visits and visitors as the totals.
     */
    private List<Counted> goalConversions(final ReadableSite site, final String name, final StatsRange range,
            final List<GoalRepository.StoredGoal> stored, final Filters filters) {
        final List<GoalRepository.Definition> definitions = stored.stream().map(GoalRepository.StoredGoal::definition)
                .toList();
        final List<Long> converted = goalConversions.get(new ConversionsKey(site.siteId(), name, range, definitions,
                filters), key -> countConversions(site, name, range, definitions, filters));
        final Map<Metric, Long> totals = new EnumMap<>(Metric.class);
        final List<Counted> counted = new ArrayList<>();
        for (int i = 0; i < definitions.size(); i++) {
            final Metric metric = definitions.get(i).countBy() == GoalRepository.CountBy.VISITS ? Metric.VISITS
                    : Metric.VISITORS;
            final long total = totals.computeIfAbsent(metric,
                    asked -> number(totals(site, name, range, Set.of(asked), filters).get(asked)));
            counted.add(new Counted(converted.get(i), total));
        }
        return List.copyOf(counted);
    }

    /** The goals' conversions in a range, in their order: the visits ones and the visitors ones in a query each. */
    private List<Long> countConversions(final ReadableSite site, final String name, final StatsRange range,
            final List<GoalRepository.Definition> definitions, final Filters filters) {
        final List<Filters.Condition> byVisits = new ArrayList<>();
        final List<Filters.Condition> byVisitors = new ArrayList<>();
        for (final GoalRepository.Definition definition : definitions) {
            (definition.countBy() == GoalRepository.CountBy.VISITS ? byVisits : byVisitors)
                    .add(definition.condition());
        }
        final Iterator<Long> visits = stats.goalVisits(site, name, range, filters, byVisits).iterator();
        final Iterator<Long> visitors = stats.goalVisitors(site, name, range, filters, byVisitors).iterator();
        final List<Long> conversions = new ArrayList<>();
        for (final GoalRepository.Definition definition : definitions) {
            conversions.add(definition.countBy() == GoalRepository.CountBy.VISITS ? visits.next() : visitors.next());
        }
        return List.copyOf(conversions);
    }

    @Override
    public ResponseEntity<StatsFunnel> getStatsFunnel(final UUID siteId, final UUID funnelId,
            final @Nullable String environment, final RangePreset range, final @Nullable LocalDate from,
            final @Nullable LocalDate to, final @Nullable List<String> filter) {
        final ReadableSite site = readable(siteId);
        final FunnelRepository.StoredFunnel funnel = funnels.find(site.siteId(), funnelId)
                .orElseThrow(() -> new FunnelNotFoundException("No funnel with this ID."));
        final String name = environment(site, environment);
        final StatsRange resolved = range(site, range, from, to);
        final Filters filters = Filters.parse(filter);
        final List<FunnelRepository.Step> steps = funnel.definition().steps();
        final List<Long> visits = funnelVisits.get(new FunnelKey(site.siteId(), name, resolved, steps, filters),
                key -> stats.funnel(site, name, resolved, steps.stream().map(FunnelRepository.Step::condition)
                        .toList(), filters));
        final List<FunnelStepResult> results = new ArrayList<>();
        for (int i = 0; i < steps.size(); i++) {
            final FunnelRepository.Step step = steps.get(i);
            final long reached = visits.get(i);
            final long before = i == 0 ? reached : visits.get(i - 1);
            results.add(new FunnelStepResult(FunnelStepType.fromValue(step.type().apiName()), step.path(),
                    step.eventName(), reached, conversionRate(reached, visits.getFirst()), before - reached,
                    i == 0 ? null : conversionRate(before - reached, before)));
        }
        return ResponseEntity.ok(new StatsFunnel(site.siteId(), name, resolved(resolved), funnel.id(),
                funnel.definition().name(), results));
    }

    @Override
    public ResponseEntity<StatsRevenue> getStatsRevenue(final UUID siteId, final @Nullable String environment,
            final RangePreset range, final @Nullable LocalDate from, final @Nullable LocalDate to,
            final @Nullable List<String> filter, final @Nullable String compare, final @Nullable LocalDate compareFrom,
            final @Nullable LocalDate compareTo) {
        final ReadableSite site = readable(siteId);
        final String name = environment(site, environment);
        final StatsRange resolved = range(site, range, from, to);
        final @Nullable StatsRange comparison = comparison(site, resolved, compare, compareFrom, compareTo);
        final Filters filters = Filters.parse(filter);
        final RevenueReport.Report report = revenueReport(site, name, resolved, filters);
        final RevenueReport.@Nullable Report compared = comparison == null ? null
                : revenueReport(site, name, comparison, filters);
        final RevenueReport.@Nullable RatesUsed rates = report.rates();
        return ResponseEntity.ok(new StatsRevenue(site.siteId(), name, resolved(resolved),
                ReportingCurrency.fromValue(site.reportingCurrency()), amount(report.total().gross()),
                amount(report.total().refunds()), amount(report.total().net()), report.revenueEvents(),
                report.refundEvents(),
                rates == null ? null : new RevenueRates(RevenueRates.SourceEnum.ECB, rates.first(), rates.last()),
                report.currencies().stream().map(total -> new RevenueCurrencyTotal(total.currency(),
                        amount(total.amounts().gross()), amount(total.amounts().refunds()),
                        amount(total.amounts().net()), total.revenueEvents(), total.refundEvents(),
                        total.unconvertedEvents())).toList(),
                report.days().entrySet().stream().map(day -> new RevenueDay(day.getKey(),
                        amount(day.getValue().gross()), amount(day.getValue().refunds()),
                        amount(day.getValue().net()))).toList(),
                compared == null || comparison == null ? null : new StatsRevenueComparison(resolved(comparison),
                        amount(compared.total().gross()), amount(compared.total().refunds()),
                        amount(compared.total().net()), compared.revenueEvents(), compared.refundEvents())));
    }

    /** The revenue report of a range, from the cache for 10 seconds. */
    private RevenueReport.Report revenueReport(final ReadableSite site, final String name, final StatsRange range,
            final Filters filters) {
        return revenue.get(new RevenueKey(site.siteId(), name, site.reportingCurrency(), range, filters),
                key -> RevenueReport.of(stats.revenue(site, name, range, filters), site.reportingCurrency(),
                        range.from(), range.to()));
    }

    private static String amount(final BigDecimal amount) {
        return amount.toPlainString();
    }

    /** Conversions ÷ total, rounded to three decimal places; {@code null} when the total is 0. */
    static @Nullable BigDecimal conversionRate(final long conversions, final long total) {
        return total == 0 ? null
                : BigDecimal.valueOf(conversions).divide(BigDecimal.valueOf(total), 3, RoundingMode.HALF_UP);
    }

    private static long number(final @Nullable Number value) {
        return value == null ? 0 : value.longValue();
    }

    private Map<Metric, @Nullable Number> totals(final ReadableSite site, final String name, final StatsRange range,
            final Set<Metric> asked, final Filters filters) {
        return totals.get(new AggregateKey(site.siteId(), name, range, asked, filters),
                key -> stats.aggregate(site, name, range, asked, filters));
    }

    private static AggregateResults results(final Map<Metric, @Nullable Number> values, final Set<Metric> asked) {
        return new AggregateResults(countResult(values.get(Metric.PAGEVIEWS)), countResult(values.get(Metric.VISITORS)),
                values.get(Metric.AVERAGE_DAILY_VISITORS) instanceof final BigDecimal average
                        ? new AggregateResultsAverageDailyVisitors(average) : null,
                countResult(values.get(Metric.CUSTOM_EVENTS)), countResult(values.get(Metric.VISITS)),
                // Asked for but without a value (no visits) is {"value": null}; not asked for is absent.
                asked.contains(Metric.BOUNCE_RATE)
                        ? new AggregateResultsBounceRate((BigDecimal) values.get(Metric.BOUNCE_RATE))
                        : null,
                asked.contains(Metric.VISIT_DURATION)
                        ? new AggregateResultsVisitDuration(integer(values.get(Metric.VISIT_DURATION)))
                        : null,
                asked.contains(Metric.VIEWS_PER_VISIT)
                        ? new AggregateResultsViewsPerVisit((BigDecimal) values.get(Metric.VIEWS_PER_VISIT))
                        : null);
    }

    @Override
    public ResponseEntity<StatsTimeseries> getStatsTimeseries(final UUID siteId, final @Nullable String environment,
            final RangePreset range, final @Nullable LocalDate from, final @Nullable LocalDate to,
            final @Nullable List<String> filter, final @Nullable String compare, final @Nullable LocalDate compareFrom,
            final @Nullable LocalDate compareTo, final String interval, final @Nullable Set<TimeseriesMetric> metrics) {
        final ReadableSite site = readable(siteId);
        final String name = environment(site, environment);
        final StatsRange resolved = range(site, range, from, to);
        final @Nullable StatsRange comparison = comparison(site, resolved, compare, compareFrom, compareTo);
        final Filters filters = Filters.parse(filter);
        final Interval length = Interval.parse(interval);
        final Set<Metric> asked = metrics(metrics, TimeseriesMetric::getValue, Metric.TIMESERIES);
        return ResponseEntity.ok(timeseries(site, name, resolved, comparison, length, asked, filters));
    }

    private StatsTimeseries timeseries(final ReadableSite site, final String name, final StatsRange resolved,
            final @Nullable StatsRange comparison, final Interval length, final Set<Metric> asked,
            final Filters filters) {
        final Instant now = clock.instant();
        return new StatsTimeseries(site.siteId(), name, resolved(resolved),
                StatsTimeseries.IntervalEnum.valueOf(length.name()),
                timeseriesPoints(site, name, resolved, length, asked, filters, now),
                comparison == null ? null : new StatsTimeseriesComparison(resolved(comparison),
                        timeseriesPoints(site, name, comparison, length, asked, filters, now)));
    }

    private List<TimeseriesPoint> timeseriesPoints(final ReadableSite site, final String name, final StatsRange range,
            final Interval length, final Set<Metric> asked, final Filters filters, final Instant now) {
        final List<StatsRepository.Point> stored = series.get(
                new TimeseriesKey(site.siteId(), name, range, length, asked, filters),
                key -> stats.timeseries(site, name, range, length, asked, filters));
        return points(range, length, asked, stored, now).stream()
                .map(point -> new TimeseriesPoint(point.start().atZone(range.timezone()).toOffsetDateTime(),
                        count(point.values().get(Metric.PAGEVIEWS)),
                        count(point.values().get(Metric.VISITORS)),
                        count(point.values().get(Metric.CUSTOM_EVENTS)),
                        count(point.values().get(Metric.VISITS)),
                        (BigDecimal) point.values().get(Metric.BOUNCE_RATE)))
                .toList();
    }

    /**
     * Every interval of the range up to now, oldest first, with the stored values and zeros where nothing was
     * stored. Days match by local date; hours by their start, so on a daylight-saving change the repeated hour is two
     * points and the skipped hour none.
     */
    static List<StatsRepository.Point> points(final StatsRange range, final Interval interval,
            final Set<Metric> metrics, final List<StatsRepository.Point> stored, final Instant now) {
        final ZoneId zone = range.timezone();
        // Bounce rate has no value without visits, so an interval without events has none.
        final Map<Metric, Number> zeros = metrics.stream().filter(metric -> metric != Metric.BOUNCE_RATE)
                .collect(Collectors.toMap(metric -> metric, metric -> 0L));
        final List<StatsRepository.Point> points = new ArrayList<>();
        if (interval == Interval.DAY) {
            final Map<LocalDate, StatsRepository.Point> byDate = stored.stream()
                    .collect(Collectors.toMap(point -> point.start().atZone(zone).toLocalDate(), point -> point));
            for (LocalDate date = range.from(); !date.isAfter(range.to()); date = date.plusDays(1)) {
                final StatsRepository.@Nullable Point point = byDate.get(date);
                points.add(point != null ? point
                        : new StatsRepository.Point(date.atStartOfDay(zone).toInstant(), zeros));
            }
            return points;
        }
        final Map<Instant, StatsRepository.Point> byStart = stored.stream()
                .collect(Collectors.toMap(StatsRepository.Point::start, point -> point));
        final Instant end = range.to().plusDays(1).atStartOfDay(zone).toInstant();
        for (Instant start = range.from().atStartOfDay(zone).toInstant(); start.isBefore(end) && !start.isAfter(now);
                start = start.plus(Duration.ofHours(1))) {
            points.add(byStart.getOrDefault(start, new StatsRepository.Point(start, zeros)));
        }
        return points;
    }

    @Override
    public ResponseEntity<StatsBreakdown> getStatsBreakdown(final Dimension dimension, final UUID siteId,
            final @Nullable String environment, final RangePreset range, final @Nullable LocalDate from,
            final @Nullable LocalDate to, final @Nullable List<String> filter, final String count,
            final Integer limit, final @Nullable String cursor) {
        final ReadableSite site = readable(siteId);
        final boolean visits = switch (count) {
            case "pageviews" -> false;
            case "visits" -> true;
            default -> throw new ValidationFailedException(new FieldError("#/query/count", "invalid_format",
                    "Send pageviews or visits."));
        };
        final com.openmetrics.stats.Dimension grouped = com.openmetrics.stats.Dimension.parse(dimension.getValue());
        if (visits && !grouped.groupsVisits()) {
            throw new ValidationFailedException(new FieldError("#/query/count", "out_of_range",
                    "Visits are grouped only by channel, source, medium, campaign, term and content."));
        }
        final String name = environment(site, environment);
        final StatsRange resolved = range(site, range, from, to);
        final Filters filters = Filters.parse(filter);
        final long offset = RowCursor.offset(cursor);
        if (!visits) {
            return ResponseEntity.ok(breakdown(site, name, resolved, grouped, limit, offset, filters));
        }
        final StatsRepository.Page<StatsRepository.Row> page = breakdowns.get(
                new BreakdownKey(site.siteId(), name, resolved, grouped, limit, offset, filters, true),
                key -> stats.visitBreakdown(site, name, resolved, grouped, limit, offset, filters));
        return ResponseEntity.ok(breakdown(site, name, resolved, grouped, offset, page));
    }

    private StatsBreakdown breakdown(final ReadableSite site, final String name, final StatsRange resolved,
            final com.openmetrics.stats.Dimension grouped, final int limit, final long offset, final Filters filters) {
        final StatsRepository.Page<StatsRepository.Row> page = breakdowns.get(
                new BreakdownKey(site.siteId(), name, resolved, grouped, limit, offset, filters),
                key -> stats.breakdown(site, name, resolved, grouped, limit, offset, filters));
        return breakdown(site, name, resolved, grouped, offset, page);
    }

    private StatsBreakdown breakdown(final ReadableSite site, final String name, final StatsRange resolved,
            final com.openmetrics.stats.Dimension grouped, final long offset,
            final StatsRepository.Page<StatsRepository.Row> page) {
        return new StatsBreakdown(site.siteId(), name, resolved(resolved), Dimension.fromValue(grouped.apiName()),
                collected(site, grouped) ? null : Boolean.TRUE, page.rows().stream().map(row -> new BreakdownRow(
                        row.value(), count(row.visitors()), count(row.pageviews()),
                        row.visits() == null ? null : count(row.visits()))).toList(),
                RowCursor.next(offset, page.rows().size(), page.more()));
    }

    @Override
    public ResponseEntity<ReportResults> getReportResults(final UUID siteId, final UUID reportId) {
        final ReadableSite site = readable(siteId);
        final ReportRepository.StoredReport report = reports.find(site.siteId(), reportId)
                .orElseThrow(() -> new ReportNotFoundException("No report with this ID."));
        return ResponseEntity.ok(report(site, report.spec(), Reports.DEFINITION, report.id(), report.name()));
    }

    @Override
    public ResponseEntity<ReportResults> previewReport(final UUID siteId, final ReportDefinition reportDefinition,
            final @Nullable String idempotencyKey) {
        final ReadableSite site = readable(siteId);
        final ReportSpec spec = ReportDefinitions.read(reportDefinition, "",
                environment -> siteAccess.hasEnvironment(site, environment));
        return ResponseEntity.ok(report(site, spec, "", null, null));
    }

    /**
     * Runs a report as the Stats API operation of its type, through the same methods, cache and query limits, so its
     * numbers are that operation's for the same parameters.
     */
    private ReportResults report(final ReadableSite site, final ReportSpec spec, final String pointer,
            final @Nullable UUID reportId, final @Nullable String reportName) {
        final String name = spec.environment();
        if (!ENVIRONMENT.equals(name) && !siteAccess.hasEnvironment(site, name)) {
            throw new ValidationFailedException(new FieldError(pointer + "/environment", "out_of_range",
                    "The site has no environment with this name."));
        }
        final StatsRange resolved = ReportDefinitions.range(spec, site, clock, pointer);
        final Filters filters = Filters.parse(spec.filters(), pointer + "/filters");
        final ReportDefinition definition = ReportDefinitions.write(spec);
        return switch (spec.type()) {
            case TOTALS -> new ReportResults(reportId, reportName, definition,
                    aggregate(site, name, resolved, null, spec.metricSet(), filters), null, null);
            case TIMESERIES -> new ReportResults(reportId, reportName, definition, null,
                    timeseries(site, name, resolved, null, Objects.requireNonNull(spec.interval()),
                            spec.metricSet(), filters), null);
            case BREAKDOWN -> new ReportResults(reportId, reportName, definition, null, null,
                    breakdown(site, name, resolved, Objects.requireNonNull(spec.dimension()),
                            Objects.requireNonNull(spec.limit()), 0, filters));
        };
    }

    /**
     * Whether the site still stores a dimension: region and city depend on its location precision (feature P8).
     * Events stored before a change keep their region and city, so the breakdown still shows them.
     */
    static boolean collected(final ReadableSite site, final com.openmetrics.stats.Dimension dimension) {
        return switch (dimension) {
            case REGION -> site.locationPrecision().keepsRegion();
            case CITY -> site.locationPrecision().keepsCity();
            default -> true;
        };
    }

    @Override
    public ResponseEntity<StatsEvents> getStatsEvents(final UUID siteId, final @Nullable String environment,
            final RangePreset range, final @Nullable LocalDate from, final @Nullable LocalDate to,
            final @Nullable List<String> filter, final Integer limit, final @Nullable String cursor) {
        final ReadableSite site = readable(siteId);
        final String name = environment(site, environment);
        final StatsRange resolved = range(site, range, from, to);
        final Filters filters = Filters.parse(filter);
        final long offset = RowCursor.offset(cursor);
        final StatsRepository.Page<StatsRepository.EventRow> page = events.get(
                new EventsKey(site.siteId(), name, resolved, limit, offset, filters),
                key -> stats.events(site, name, resolved, limit, offset, filters));
        return ResponseEntity.ok(new StatsEvents(site.siteId(), name, resolved(resolved),
                page.rows().stream().map(row -> new EventRow(row.name(), count(row.customEvents()),
                        count(row.visitors()))).toList(),
                RowCursor.next(offset, page.rows().size(), page.more())));
    }

    @Override
    public ResponseEntity<StatsPages> getStatsPages(final UUID siteId, final @Nullable String environment,
            final RangePreset range, final @Nullable LocalDate from, final @Nullable LocalDate to,
            final @Nullable List<String> filter, final PageSort sort, final Integer limit, final @Nullable String cursor) {
        final ReadableSite site = readable(siteId);
        final String name = environment(site, environment);
        final StatsRange resolved = range(site, range, from, to);
        final Filters filters = Filters.parse(filter);
        final com.openmetrics.stats.PageSort column = com.openmetrics.stats.PageSort.parse(sort.getValue());
        final long offset = RowCursor.offset(cursor);
        final StatsRepository.Page<StatsRepository.PageRow> page = pages.get(
                new PagesKey(site.siteId(), name, resolved, column, limit, offset, filters),
                key -> stats.pages(site, name, resolved, column, limit, offset, filters));
        return ResponseEntity.ok(new StatsPages(site.siteId(), name, resolved(resolved), sort,
                page.rows().stream().map(row -> new PageRow(row.page(), count(row.entries()),
                        row.bounceRate().orElse(null), count(row.exits()), count(row.pageviews()),
                        row.timeOnPage().map(time -> integer(time.toSeconds())).orElse(null),
                        row.scrollDepth().orElse(null))).toList(),
                RowCursor.next(offset, page.rows().size(), page.more())));
    }

    @Override
    public ResponseEntity<StatsRealtime> getStatsRealtime(final UUID siteId, final @Nullable String environment) {
        final ReadableSite site = readable(siteId);
        final String name = environment(site, environment);
        final Realtime now = realtime.get(new RealtimeKey(site.siteId(), name), key -> {
            final Instant asOf = clock.instant();
            return new Realtime(stats.realtime(site, name, asOf.minus(REALTIME_WINDOW), asOf), asOf);
        });
        return ResponseEntity.ok(new StatsRealtime(count(now.visitors()), StatsRealtime.WindowMinutesEnum.NUMBER_5,
                now.asOf().atOffset(ZoneOffset.UTC)));
    }

    @Override
    public ResponseEntity<StatsLive> getStatsLive(final UUID siteId, final @Nullable String environment,
            final @Nullable List<String> filter) {
        final ReadableSite site = readable(siteId);
        final String name = environment(site, environment);
        final Filters filters = Filters.parse(filter);
        final Live now = live.get(new LiveKey(site.siteId(), name, filters), key -> {
            final Instant asOf = clock.instant();
            final Instant first = firstRecentMinute(asOf);
            final Instant from = recentWindowStart(asOf);
            return new Live(stats.realtime(site, name, asOf.minus(REALTIME_WINDOW), asOf, filters), asOf,
                    minutes(first, stats.liveMinutes(site, name, from, asOf, filters)),
                    stats.livePages(site, name, from, asOf, filters), stats.liveSources(site, name, from, asOf, filters));
        });
        return ResponseEntity.ok(new StatsLive(count(now.visitors()), StatsLive.WindowMinutesEnum.NUMBER_5,
                StatsLive.RecentMinutesEnum.NUMBER_30, now.asOf().atOffset(ZoneOffset.UTC),
                now.minutes().stream().map(minute -> new LiveMinute(minute.start().atOffset(ZoneOffset.UTC),
                        count(minute.pageviews()), count(minute.visitors()))).toList(),
                now.pages().stream().map(page -> new LivePage(Objects.requireNonNull(page.value()),
                        count(page.visitors()), count(page.pageviews()))).toList(),
                now.sources().stream().map(source -> new LiveSource(source.value(), count(source.visitors())))
                        .toList()));
    }

    /** The start of the first of the {@value #RECENT_MINUTES} minutes up to and including the minute of {@code asOf}. */
    static Instant firstRecentMinute(final Instant asOf) {
        return asOf.truncatedTo(ChronoUnit.MINUTES).minus(RECENT_MINUTES - 1, ChronoUnit.MINUTES);
    }

    /**
     * The start of the window of the recent minutes: the queries count events after it, so it is one millisecond
     * before the first minute (timestamps have milliseconds), which includes an event at that minute's first instant.
     */
    static Instant recentWindowStart(final Instant asOf) {
        return firstRecentMinute(asOf).minusMillis(1);
    }

    /** Every minute from {@code first}, those without events with zeros. */
    static List<StatsRepository.LiveMinute> minutes(final Instant first, final List<StatsRepository.LiveMinute> rows) {
        final Map<Instant, StatsRepository.LiveMinute> byStart = new HashMap<>();
        rows.forEach(row -> byStart.put(row.start(), row));
        final List<StatsRepository.LiveMinute> minutes = new ArrayList<>(RECENT_MINUTES);
        for (int index = 0; index < RECENT_MINUTES; index++) {
            final Instant start = first.plus(index, ChronoUnit.MINUTES);
            minutes.add(byStart.getOrDefault(start, new StatsRepository.LiveMinute(start, 0, 0)));
        }
        return List.copyOf(minutes);
    }

    /** The environment to report on: {@code production} if none is given, else one the site has. */
    private String environment(final ReadableSite site, final @Nullable String environment) {
        if (environment == null || ENVIRONMENT.equals(environment)) {
            return ENVIRONMENT;
        }
        if (!siteAccess.hasEnvironment(site, environment)) {
            throw new EnvironmentNotFoundException();
        }
        return environment;
    }

    private StatsRange range(final ReadableSite site, final RangePreset range, final @Nullable LocalDate from,
            final @Nullable LocalDate to) {
        return StatsRange.resolve(range.getValue(), from == null ? null : from.toString(),
                to == null ? null : to.toString(), ZoneId.of(site.timezone()), retention(site), clock);
    }

    private @Nullable StatsRange comparison(final ReadableSite site, final StatsRange range,
            final @Nullable String compare, final @Nullable LocalDate compareFrom,
            final @Nullable LocalDate compareTo) {
        return range.comparison(compare, compareFrom == null ? null : compareFrom.toString(),
                compareTo == null ? null : compareTo.toString(), retention(site), clock);
    }

    /** The site's retention period: no query reads older data (section 9.1). */
    private static Period retention(final ReadableSite site) {
        return Period.ofMonths(site.retentionMonths());
    }

    private static <T> Set<Metric> metrics(final @Nullable Set<T> metrics, final Function<T, String> name,
            final Set<Metric> allowed) {
        return Metric.parse(metrics == null ? null : metrics.stream().map(name).collect(Collectors.joining(",")),
                allowed);
    }

    private static ResolvedRange resolved(final StatsRange range) {
        return new ResolvedRange(RangePreset.fromValue(range.preset().apiName()), range.from(), range.to(),
                range.timezone().getId(), range.days());
    }

    private static @Nullable CountResult countResult(final @Nullable Number value) {
        final @Nullable Long count = count(value);
        return count == null ? null : new CountResult(count);
    }

    /** A count: the contract's counts are 64-bit integers. */
    private static @Nullable Long count(final @Nullable Number value) {
        return value == null ? null : value.longValue();
    }

    /** A duration in seconds: a 32-bit integer in the contract. */
    private static @Nullable Integer integer(final @Nullable Number value) {
        return value == null ? null : Math.toIntExact(value.longValue());
    }
}

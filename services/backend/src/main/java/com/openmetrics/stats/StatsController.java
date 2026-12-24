package com.openmetrics.stats;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.api.StatsApi;
import com.openmetrics.api.model.AggregateMetric;
import com.openmetrics.api.model.BreakdownRow;
import com.openmetrics.api.model.CountResult;
import com.openmetrics.api.model.Dimension;
import com.openmetrics.api.model.EventRow;
import com.openmetrics.api.model.PageRow;
import com.openmetrics.api.model.PageSort;
import com.openmetrics.api.model.RangePreset;
import com.openmetrics.api.model.ResolvedRange;
import com.openmetrics.api.model.StatsAggregate;
import com.openmetrics.api.model.StatsAggregateResults;
import com.openmetrics.api.model.StatsAggregateResultsAverageDailyVisitors;
import com.openmetrics.api.model.StatsAggregateResultsBounceRate;
import com.openmetrics.api.model.StatsAggregateResultsViewsPerVisit;
import com.openmetrics.api.model.StatsAggregateResultsVisitDuration;
import com.openmetrics.api.model.StatsBreakdown;
import com.openmetrics.api.model.StatsEvents;
import com.openmetrics.api.model.StatsPages;
import com.openmetrics.api.model.StatsRealtime;
import com.openmetrics.api.model.StatsTimeseries;
import com.openmetrics.api.model.TimeseriesMetric;
import com.openmetrics.api.model.TimeseriesPoint;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.sites.SiteAccess;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
 * for the Events page, {@code stats/pages} for Reports → Engagement and {@code stats/realtime} for visitors
 * now.
 *
 * <p>Every request is authorized first ({@link SiteAccess}): a site the user may not read is {@code 404}, and the
 * queries use the site of that answer. Phase 1 sites have only the {@code production} environment; other names are
 * {@code 404}. Results are cached for {@value #CACHE_SECONDS} seconds per site, environment and query.
 */
@RestController
@OnlyInRoles(Role.APP)
class StatsController implements StatsApi {

    static final int CACHE_SECONDS = 10;

    private static final String ENVIRONMENT = "production";

    /** The window of visitors now. */
    static final Duration REALTIME_WINDOW = Duration.ofMinutes(5);

    private record AggregateKey(UUID siteId, String environment, StatsRange range, Set<Metric> metrics,
            Filters filters) {
    }

    private record TimeseriesKey(UUID siteId, String environment, StatsRange range, Interval interval,
            Set<Metric> metrics, Filters filters) {
    }

    private record BreakdownKey(UUID siteId, String environment, StatsRange range,
            com.openmetrics.stats.Dimension dimension, int limit, long offset, Filters filters) {
    }

    private record EventsKey(UUID siteId, String environment, StatsRange range, int limit, long offset,
            Filters filters) {
    }

    private record PagesKey(UUID siteId, String environment, StatsRange range, com.openmetrics.stats.PageSort sort,
            int limit, long offset, Filters filters) {
    }

    private record RealtimeKey(UUID siteId, String environment) {
    }

    private record Realtime(long visitors, Instant asOf) {
    }

    private final UserProfiles userProfiles;

    private final SiteAccess siteAccess;

    private final StatsRepository stats;

    private final Clock clock;

    private final Cache<AggregateKey, Map<Metric, @Nullable Number>> totals = cache();

    private final Cache<TimeseriesKey, List<StatsRepository.Point>> series = cache();

    private final Cache<BreakdownKey, StatsRepository.Page<StatsRepository.Row>> breakdowns = cache();

    private final Cache<EventsKey, StatsRepository.Page<StatsRepository.EventRow>> events = cache();

    private final Cache<PagesKey, StatsRepository.Page<StatsRepository.PageRow>> pages = cache();

    private final Cache<RealtimeKey, Realtime> realtime = cache();

    @Autowired
    StatsController(final UserProfiles userProfiles, final SiteAccess siteAccess, final StatsRepository stats) {
        this(userProfiles, siteAccess, stats, Clock.systemUTC());
    }

    StatsController(final UserProfiles userProfiles, final SiteAccess siteAccess, final StatsRepository stats,
            final Clock clock) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.siteAccess = Objects.requireNonNull(siteAccess, "siteAccess must not be null");
        this.stats = Objects.requireNonNull(stats, "stats must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    private static <K, V> Cache<K, V> cache() {
        return Caffeine.newBuilder().expireAfterWrite(Duration.ofSeconds(CACHE_SECONDS)).maximumSize(10_000).build();
    }

    @Override
    public ResponseEntity<StatsAggregate> getStatsAggregate(final UUID siteId, final @Nullable String environment,
            final RangePreset range, final @Nullable LocalDate from, final @Nullable LocalDate to,
            final @Nullable List<String> filter, final @Nullable Set<AggregateMetric> metrics) {
        final ReadableSite site = siteAccess.readable(userProfiles.current().id(), siteId);
        final String name = environment(environment);
        final StatsRange resolved = range(site, range, from, to);
        final Filters filters = Filters.parse(filter);
        final Set<Metric> asked = metrics(metrics, AggregateMetric::getValue, Metric.AGGREGATE);
        final Map<Metric, @Nullable Number> values = totals.get(
                new AggregateKey(site.siteId(), name, resolved, asked, filters),
                key -> stats.aggregate(site, name, resolved, asked, filters));
        return ResponseEntity.ok(new StatsAggregate(site.siteId(), name, resolved(resolved),
                new StatsAggregateResults(count(values.get(Metric.PAGEVIEWS)), count(values.get(Metric.VISITORS)),
                        values.get(Metric.AVERAGE_DAILY_VISITORS) instanceof final BigDecimal average
                                ? new StatsAggregateResultsAverageDailyVisitors(average) : null,
                        count(values.get(Metric.CUSTOM_EVENTS)), count(values.get(Metric.VISITS)),
                        // Asked for but without a value (no visits) is {"value": null}; not asked for is absent.
                        asked.contains(Metric.BOUNCE_RATE)
                                ? new StatsAggregateResultsBounceRate((BigDecimal) values.get(Metric.BOUNCE_RATE))
                                : null,
                        asked.contains(Metric.VISIT_DURATION)
                                ? new StatsAggregateResultsVisitDuration(integer(values.get(Metric.VISIT_DURATION)))
                                : null,
                        asked.contains(Metric.VIEWS_PER_VISIT)
                                ? new StatsAggregateResultsViewsPerVisit((BigDecimal) values.get(Metric.VIEWS_PER_VISIT))
                                : null)));
    }

    @Override
    public ResponseEntity<StatsTimeseries> getStatsTimeseries(final UUID siteId, final @Nullable String environment,
            final RangePreset range, final @Nullable LocalDate from, final @Nullable LocalDate to,
            final @Nullable List<String> filter, final String interval, final @Nullable Set<TimeseriesMetric> metrics) {
        final ReadableSite site = siteAccess.readable(userProfiles.current().id(), siteId);
        final String name = environment(environment);
        final StatsRange resolved = range(site, range, from, to);
        final Filters filters = Filters.parse(filter);
        final Interval length = Interval.parse(interval);
        final Set<Metric> asked = metrics(metrics, TimeseriesMetric::getValue, Metric.TIMESERIES);
        final List<StatsRepository.Point> stored = series.get(
                new TimeseriesKey(site.siteId(), name, resolved, length, asked, filters),
                key -> stats.timeseries(site, name, resolved, length, asked, filters));
        return ResponseEntity.ok(new StatsTimeseries(site.siteId(), name, resolved(resolved),
                StatsTimeseries.IntervalEnum.valueOf(length.name()),
                points(resolved, length, asked, stored, clock.instant()).stream()
                        .map(point -> new TimeseriesPoint(point.start().atZone(resolved.timezone()).toOffsetDateTime(),
                                integer(point.values().get(Metric.PAGEVIEWS)),
                                integer(point.values().get(Metric.VISITORS)),
                                integer(point.values().get(Metric.CUSTOM_EVENTS)),
                                integer(point.values().get(Metric.VISITS)),
                                (BigDecimal) point.values().get(Metric.BOUNCE_RATE)))
                        .toList()));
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
            final @Nullable LocalDate to, final @Nullable List<String> filter, final Integer limit,
            final @Nullable String cursor) {
        final ReadableSite site = siteAccess.readable(userProfiles.current().id(), siteId);
        final String name = environment(environment);
        final StatsRange resolved = range(site, range, from, to);
        final Filters filters = Filters.parse(filter);
        final com.openmetrics.stats.Dimension grouped = com.openmetrics.stats.Dimension.parse(dimension.getValue());
        final long offset = RowCursor.offset(cursor);
        final StatsRepository.Page<StatsRepository.Row> page = breakdowns.get(
                new BreakdownKey(site.siteId(), name, resolved, grouped, limit, offset, filters),
                key -> stats.breakdown(site, name, resolved, grouped, limit, offset, filters));
        return ResponseEntity.ok(new StatsBreakdown(site.siteId(), name, resolved(resolved), dimension,
                page.rows().stream().map(row -> new BreakdownRow(row.value(), integer(row.visitors()),
                        integer(row.pageviews()))).toList(),
                RowCursor.next(offset, page.rows().size(), page.more())));
    }

    @Override
    public ResponseEntity<StatsEvents> getStatsEvents(final UUID siteId, final @Nullable String environment,
            final RangePreset range, final @Nullable LocalDate from, final @Nullable LocalDate to,
            final @Nullable List<String> filter, final Integer limit, final @Nullable String cursor) {
        final ReadableSite site = siteAccess.readable(userProfiles.current().id(), siteId);
        final String name = environment(environment);
        final StatsRange resolved = range(site, range, from, to);
        final Filters filters = Filters.parse(filter);
        final long offset = RowCursor.offset(cursor);
        final StatsRepository.Page<StatsRepository.EventRow> page = events.get(
                new EventsKey(site.siteId(), name, resolved, limit, offset, filters),
                key -> stats.events(site, name, resolved, limit, offset, filters));
        return ResponseEntity.ok(new StatsEvents(site.siteId(), name, resolved(resolved),
                page.rows().stream().map(row -> new EventRow(row.name(), integer(row.customEvents()),
                        integer(row.visitors()))).toList(),
                RowCursor.next(offset, page.rows().size(), page.more())));
    }

    @Override
    public ResponseEntity<StatsPages> getStatsPages(final UUID siteId, final @Nullable String environment,
            final RangePreset range, final @Nullable LocalDate from, final @Nullable LocalDate to,
            final @Nullable List<String> filter, final PageSort sort, final Integer limit, final @Nullable String cursor) {
        final ReadableSite site = siteAccess.readable(userProfiles.current().id(), siteId);
        final String name = environment(environment);
        final StatsRange resolved = range(site, range, from, to);
        final Filters filters = Filters.parse(filter);
        final com.openmetrics.stats.PageSort column = com.openmetrics.stats.PageSort.parse(sort.getValue());
        final long offset = RowCursor.offset(cursor);
        final StatsRepository.Page<StatsRepository.PageRow> page = pages.get(
                new PagesKey(site.siteId(), name, resolved, column, limit, offset, filters),
                key -> stats.pages(site, name, resolved, column, limit, offset, filters));
        return ResponseEntity.ok(new StatsPages(site.siteId(), name, resolved(resolved), sort,
                page.rows().stream().map(row -> new PageRow(row.page(), integer(row.entries()),
                        row.bounceRate().orElse(null), integer(row.exits()), integer(row.pageviews()),
                        row.timeOnPage().map(time -> integer(time.toSeconds())).orElse(null))).toList(),
                RowCursor.next(offset, page.rows().size(), page.more())));
    }

    @Override
    public ResponseEntity<StatsRealtime> getStatsRealtime(final UUID siteId, final @Nullable String environment) {
        final ReadableSite site = siteAccess.readable(userProfiles.current().id(), siteId);
        final String name = environment(environment);
        final Realtime now = realtime.get(new RealtimeKey(site.siteId(), name), key -> {
            final Instant asOf = clock.instant();
            return new Realtime(stats.realtime(site, name, asOf.minus(REALTIME_WINDOW), asOf), asOf);
        });
        return ResponseEntity.ok(new StatsRealtime(integer(now.visitors()), StatsRealtime.WindowMinutesEnum.NUMBER_5,
                now.asOf().atOffset(ZoneOffset.UTC)));
    }

    private static String environment(final @Nullable String environment) {
        if (environment != null && !ENVIRONMENT.equals(environment)) {
            throw new EnvironmentNotFoundException();
        }
        return ENVIRONMENT;
    }

    private StatsRange range(final ReadableSite site, final RangePreset range, final @Nullable LocalDate from,
            final @Nullable LocalDate to) {
        return StatsRange.resolve(range.getValue(), from == null ? null : from.toString(),
                to == null ? null : to.toString(), ZoneId.of(site.timezone()), clock);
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

    private static @Nullable CountResult count(final @Nullable Number value) {
        final @Nullable Integer count = integer(value);
        return count == null ? null : new CountResult(count);
    }

    /** The contract's counts are 32-bit integers. */
    private static @Nullable Integer integer(final @Nullable Number value) {
        return value == null ? null : Math.toIntExact(value.longValue());
    }
}

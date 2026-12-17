package com.openmetrics.stats;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.RequestIds;
import com.openmetrics.Role;
import com.openmetrics.api.StatsApi;
import com.openmetrics.api.model.AggregateMetric;
import com.openmetrics.api.model.CountResult;
import com.openmetrics.api.model.Dimension;
import com.openmetrics.api.model.RangePreset;
import com.openmetrics.api.model.ResolvedRange;
import com.openmetrics.api.model.StatsAggregate;
import com.openmetrics.api.model.StatsAggregateResults;
import com.openmetrics.api.model.StatsAggregateResultsAverageDailyVisitors;
import com.openmetrics.api.model.StatsBreakdown;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Stats API for the dashboard cards and the traffic chart: {@code stats/aggregate} and {@code stats/timeseries}
 * (contracts/openapi.yaml, docs/metrics.md).
 *
 * <p>Every request is authorized first ({@link SiteAccess}): a site the user may not read is {@code 404}, and the
 * queries use the site of that answer. Phase 1 sites have only the {@code production} environment; other names are
 * {@code 404}. Results are cached for {@value #CACHE_SECONDS} seconds per site, environment, range and metrics.
 */
@RestController
@OnlyInRoles(Role.APP)
class StatsController implements StatsApi {

    static final int CACHE_SECONDS = 10;

    private static final String ENVIRONMENT = "production";

    private record AggregateKey(UUID siteId, String environment, StatsRange range, Set<Metric> metrics) {
    }

    private record TimeseriesKey(UUID siteId, String environment, StatsRange range, Interval interval,
            Set<Metric> metrics) {
    }

    private final UserProfiles userProfiles;

    private final SiteAccess siteAccess;

    private final StatsRepository stats;

    private final Clock clock;

    private final Cache<AggregateKey, Map<Metric, Number>> totals = cache();

    private final Cache<TimeseriesKey, List<StatsRepository.Point>> series = cache();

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
            final @Nullable Set<AggregateMetric> metrics) {
        final ReadableSite site = siteAccess.readable(userProfiles.current().id(), siteId);
        final String name = environment(environment);
        final StatsRange resolved = range(site, range, from, to);
        final Set<Metric> asked = metrics(metrics, AggregateMetric::getValue, Metric.AGGREGATE);
        final Map<Metric, Number> values = totals.get(new AggregateKey(site.siteId(), name, resolved, asked),
                key -> stats.aggregate(site, name, resolved, asked));
        return ResponseEntity.ok(new StatsAggregate(site.siteId(), name, resolved(resolved),
                new StatsAggregateResults(count(values.get(Metric.PAGEVIEWS)), count(values.get(Metric.VISITORS)),
                        values.get(Metric.AVERAGE_DAILY_VISITORS) instanceof final BigDecimal average
                                ? new StatsAggregateResultsAverageDailyVisitors(average) : null,
                        count(values.get(Metric.CUSTOM_EVENTS)))));
    }

    @Override
    public ResponseEntity<StatsTimeseries> getStatsTimeseries(final UUID siteId, final @Nullable String environment,
            final RangePreset range, final @Nullable LocalDate from, final @Nullable LocalDate to,
            final String interval, final @Nullable Set<TimeseriesMetric> metrics) {
        final ReadableSite site = siteAccess.readable(userProfiles.current().id(), siteId);
        final String name = environment(environment);
        final StatsRange resolved = range(site, range, from, to);
        final Interval length = Interval.parse(interval);
        final Set<Metric> asked = metrics(metrics, TimeseriesMetric::getValue, Metric.TIMESERIES);
        final List<StatsRepository.Point> stored = series.get(
                new TimeseriesKey(site.siteId(), name, resolved, length, asked),
                key -> stats.timeseries(site, name, resolved, length, asked));
        return ResponseEntity.ok(new StatsTimeseries(site.siteId(), name, resolved(resolved),
                StatsTimeseries.IntervalEnum.valueOf(length.name()),
                points(resolved, length, asked, stored, clock.instant()).stream()
                        .map(point -> new TimeseriesPoint(point.start().atZone(resolved.timezone()).toOffsetDateTime(),
                                integer(point.values().get(Metric.PAGEVIEWS)),
                                integer(point.values().get(Metric.VISITORS)),
                                integer(point.values().get(Metric.CUSTOM_EVENTS))))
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
        final Map<Metric, Long> zeros = metrics.stream().collect(Collectors.toMap(metric -> metric, metric -> 0L));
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
            final @Nullable LocalDate to, final Integer limit, final @Nullable String cursor) {
        siteAccess.readable(userProfiles.current().id(), siteId);
        return notImplemented("stats/breakdown");
    }

    @Override
    public ResponseEntity<StatsRealtime> getStatsRealtime(final UUID siteId, final @Nullable String environment) {
        siteAccess.readable(userProfiles.current().id(), siteId);
        return notImplemented("stats/realtime");
    }

    /**
     * For a user who may read the site, until #60 implements the operation; no reason code, as the catalogue has
     * none for 501.
     */
    private static <T> ResponseEntity<T> notImplemented(final String operation) {
        final ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_IMPLEMENTED,
                operation + " is not implemented yet.");
        RequestIds.current().ifPresent(id -> problem.setProperty("request_id", id));
        return ResponseEntity.of(problem)
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_PROBLEM_JSON_VALUE)
                .build();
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

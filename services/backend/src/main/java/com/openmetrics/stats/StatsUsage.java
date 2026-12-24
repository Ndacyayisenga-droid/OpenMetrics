package com.openmetrics.stats;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Arrays;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Counts which reports, breakdowns, filters, ranges and comparisons the Stats API answers, for the Phase 2 usage
 * review (docs/validation/phase-2.md). Only successful requests count, and only allow-listed names are recorded:
 * never a site, a user, a date or a filter's value. A name outside the lists is recorded as {@code other}.
 *
 * <ul>
 *   <li>{@value #REQUESTS} with the tags {@code report}, {@code dimension}, {@code range} and {@code compare}</li>
 *   <li>{@value #FILTERS} with the tag {@code field}, once for each filter of a request</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
@OnlyInRoles(Role.APP)
class StatsUsage implements WebMvcConfigurer, HandlerInterceptor {

    /** The counter of answered Stats API requests. */
    static final String REQUESTS = "openmetrics.stats.requests";

    /** The counter of the filters of answered Stats API requests. */
    static final String FILTERS = "openmetrics.stats.filters";

    /** The tag value of a parameter a request does not send. */
    static final String NONE = "none";

    /** The tag value of a name outside the allow-list. */
    static final String OTHER = "other";

    private static final String PATTERN = "/api/v1/sites/*/stats/**";

    private static final Set<String> REPORTS = Set.of("aggregate", "timeseries", "breakdown", "events", "pages",
            "realtime", "live", "conversions", "revenue", "funnels");

    private static final Set<String> RANGES = Set.of("today", "yesterday", "7d", "30d", "90d", "month", "last_month",
            "custom");

    private static final Set<String> COMPARISONS = Set.of("previous_period", "previous_year", "custom");

    private static final Set<String> DIMENSIONS = Arrays.stream(Dimension.values()).map(Dimension::apiName)
            .collect(Collectors.toUnmodifiableSet());

    private final MeterRegistry meters;

    StatsUsage(final MeterRegistry meters) {
        this.meters = Objects.requireNonNull(meters, "meters must not be null");
    }

    @Override
    public void addInterceptors(final InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns(PATTERN);
    }

    @Override
    public void afterCompletion(final HttpServletRequest request, final HttpServletResponse response,
            final Object handler, final @Nullable Exception exception) {
        if (exception != null || response.getStatus() >= 400 || !"GET".equals(request.getMethod())) {
            return;
        }
        meters.counter(REQUESTS,
                "report", allowed(report(request.getRequestURI()), REPORTS),
                "dimension", allowed(request.getParameter("dimension"), DIMENSIONS),
                "range", allowed(request.getParameter("range"), RANGES),
                "compare", allowed(request.getParameter("compare"), COMPARISONS)).increment();
        final String @Nullable [] filters = request.getParameterValues("filter");
        if (filters != null) {
            for (final String filter : filters) {
                final int colon = filter.indexOf(':');
                meters.counter(FILTERS, "field", allowed(colon < 0 ? filter : filter.substring(0, colon), DIMENSIONS))
                        .increment();
            }
        }
    }

    /**
     * The report of a Stats API path: the segment after {@code /stats/}.
     *
     * @param path the request path, for example {@code /api/v1/sites/abc/stats/breakdown}
     * @return the segment, or {@code null} if the path has none
     */
    static @Nullable String report(final String path) {
        final int start = path.indexOf("/stats/");
        if (start < 0) {
            return null;
        }
        final String rest = path.substring(start + "/stats/".length());
        final int end = rest.indexOf('/');
        return end < 0 ? rest : rest.substring(0, end);
    }

    /**
     * The tag value of a parameter.
     *
     * @param value the parameter, or {@code null} if the request does not send it
     * @param names the allowed names
     * @return the value if it is allowed, {@value #NONE} if it is missing or empty, else {@value #OTHER}
     */
    static String allowed(final @Nullable String value, final Set<String> names) {
        if (value == null || value.isEmpty()) {
            return NONE;
        }
        return names.contains(value) ? value : OTHER;
    }
}

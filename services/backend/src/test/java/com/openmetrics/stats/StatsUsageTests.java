package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class StatsUsageTests {

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    private final StatsUsage usage = new StatsUsage(meters);

    private static MockHttpServletRequest request(final String report) {
        final MockHttpServletRequest request = new MockHttpServletRequest("GET",
                "/api/v1/sites/5c4f2a8e-0000-4000-8000-000000000001/stats/" + report);
        request.setRequestURI("/api/v1/sites/5c4f2a8e-0000-4000-8000-000000000001/stats/" + report);
        return request;
    }

    private static MockHttpServletResponse status(final int status) {
        final MockHttpServletResponse response = new MockHttpServletResponse();
        response.setStatus(status);
        return response;
    }

    private double requests(final String report, final String dimension, final String range, final String compare) {
        return meters.get(StatsUsage.REQUESTS).tags("report", report, "dimension", dimension, "range", range,
                "compare", compare).counter().count();
    }

    private double filters(final String field) {
        return meters.get(StatsUsage.FILTERS).tag("field", field).counter().count();
    }

    @Test
    void shouldCountTheReportDimensionRangeComparisonAndFilterFields() {
        // GIVEN
        final MockHttpServletRequest request = request("breakdown");
        request.setParameter("dimension", "country");
        request.setParameter("range", "30d");
        request.setParameter("compare", "previous_year");
        request.setParameter("filter", "page:contains:/pricing", "device:is:mobile", "page:is:/");

        // WHEN
        usage.afterCompletion(request, status(200), new Object(), null);

        // THEN
        assertThat(requests("breakdown", "country", "30d", "previous_year")).as("requests").isEqualTo(1);
        assertThat(filters("page")).as("page filters").isEqualTo(2);
        assertThat(filters("device")).as("device filters").isEqualTo(1);
    }

    @Test
    void shouldRecordMissingParametersAsNoneAndUnknownNamesAsOther() {
        // GIVEN
        final MockHttpServletRequest request = request("funnels/5c4f2a8e-0000-4000-8000-000000000002");
        request.setParameter("range", "secret-value");
        request.setParameter("dimension", "");
        request.setParameter("filter", "email:is:someone@example.com");

        // WHEN
        usage.afterCompletion(request, status(200), new Object(), null);

        // THEN
        assertThat(requests("funnels", "none", "other", "none")).as("requests").isEqualTo(1);
        assertThat(filters("other")).as("unknown filter field").isEqualTo(1);
    }

    @Test
    void shouldNeverRecordAValueOrASite() {
        // GIVEN
        final MockHttpServletRequest request = request("pages");
        request.setParameter("range", "custom");
        request.setParameter("from", "2026-01-01");
        request.setParameter("filter", "page:is:/private-path", "nocolon");

        // WHEN
        usage.afterCompletion(request, status(200), new Object(), null);

        // THEN
        final List<String> tags = meters.getMeters().stream().map(Meter::getId)
                .flatMap(id -> id.getTags().stream()).map(tag -> tag.getKey() + "=" + tag.getValue()).toList();
        assertThat(tags).as("tags").noneMatch(tag -> tag.contains("private-path") || tag.contains("5c4f2a8e")
                || tag.contains("2026") || tag.contains("nocolon"));
        assertThat(filters("other")).as("a filter without a colon").isEqualTo(1);
    }

    @Test
    void shouldCountOnlyAnsweredGetRequests() {
        // GIVEN
        final MockHttpServletRequest post = request("aggregate");
        post.setMethod("POST");

        // WHEN
        usage.afterCompletion(request("aggregate"), status(422), new Object(), null);
        usage.afterCompletion(request("aggregate"), status(404), new Object(), null);
        usage.afterCompletion(request("aggregate"), status(200), new Object(), new IllegalStateException("failed"));
        usage.afterCompletion(post, status(200), new Object(), null);
        usage.afterCompletion(request("aggregate"), status(399), new Object(), null);

        // THEN
        assertThat(meters.find(StatsUsage.REQUESTS).counters()).as("counters").hasSize(1);
        assertThat(requests("aggregate", "none", "none", "none")).as("the 399 answer").isEqualTo(1);
    }

    @Test
    void shouldTakeTheReportFromTheSegmentAfterStats() {
        assertThat(StatsUsage.report("/api/v1/sites/abc/stats/aggregate")).as("last segment").isEqualTo("aggregate");
        assertThat(StatsUsage.report("/api/v1/sites/abc/stats/funnels/def")).as("middle segment")
                .isEqualTo("funnels");
        assertThat(StatsUsage.report("/api/v1/sites/abc")).as("no stats segment").isNull();
    }

    @Test
    void shouldAllowOnlyListedNames() {
        final Set<String> names = Set.of("a");
        assertThat(StatsUsage.allowed("a", names)).as("listed").isEqualTo("a");
        assertThat(StatsUsage.allowed("b", names)).as("unlisted").isEqualTo(StatsUsage.OTHER);
        assertThat(StatsUsage.allowed("", names)).as("empty").isEqualTo(StatsUsage.NONE);
        assertThat(StatsUsage.allowed(null, names)).as("missing").isEqualTo(StatsUsage.NONE);
    }
}

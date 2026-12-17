package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.stats.StatsRepository.Point;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class StatsControllerTests {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    private static final Set<Metric> PAGEVIEWS = Set.of(Metric.PAGEVIEWS);

    private static StatsRange range(final String from, final String to) {
        return new StatsRange(StatsRange.Preset.CUSTOM, LocalDate.parse(from), LocalDate.parse(to), BERLIN);
    }

    private static Instant berlin(final String localDateTime) {
        return LocalDateTime.parse(localDateTime).atZone(BERLIN).toInstant();
    }

    private static final Instant LATER = Instant.parse("2030-01-01T00:00:00Z");

    @Test
    void shouldReturnEveryDayWithZerosWhereNothingWasStored() {
        // GIVEN
        final Point stored = new Point(berlin("2026-12-02T00:00"), Map.of(Metric.PAGEVIEWS, 7L));

        // WHEN
        final List<Point> points = StatsController.points(range("2026-12-01", "2026-12-03"), Interval.DAY, PAGEVIEWS,
                List.of(stored), LATER);

        // THEN
        assertThat(points).as("days").containsExactly(
                new Point(berlin("2026-12-01T00:00"), Map.of(Metric.PAGEVIEWS, 0L)), stored,
                new Point(berlin("2026-12-03T00:00"), Map.of(Metric.PAGEVIEWS, 0L)));
    }

    @Test
    void shouldReturnZerosForEveryRequestedMetric() {
        // WHEN
        final List<Point> points = StatsController.points(range("2026-12-01", "2026-12-01"), Interval.DAY,
                Set.of(Metric.VISITORS, Metric.CUSTOM_EVENTS), List.of(), LATER);

        // THEN
        assertThat(points).as("day").containsExactly(new Point(berlin("2026-12-01T00:00"),
                Map.of(Metric.VISITORS, 0L, Metric.CUSTOM_EVENTS, 0L)));
    }

    @Test
    void shouldMatchHoursByTheirStart() {
        // GIVEN
        final Point stored = new Point(berlin("2026-12-01T13:00"), Map.of(Metric.PAGEVIEWS, 3L));

        // WHEN
        final List<Point> points = StatsController.points(range("2026-12-01", "2026-12-01"), Interval.HOUR,
                PAGEVIEWS, List.of(stored), LATER);

        // THEN
        assertThat(points).as("hours").hasSize(24);
        assertThat(points.getFirst().start()).as("first").isEqualTo(berlin("2026-12-01T00:00"));
        assertThat(points.getLast().start()).as("last").isEqualTo(berlin("2026-12-01T23:00"));
        assertThat(points.get(13)).as("13:00").isEqualTo(stored);
        assertThat(points.get(12).values()).as("12:00").isEqualTo(Map.of(Metric.PAGEVIEWS, 0L));
    }

    @ParameterizedTest
    @CsvSource({"2026-10-25, 25", "2026-03-29, 23", "2026-12-01, 24"})
    void shouldFollowDaylightSavingChanges(final String date, final int hours) {
        // WHEN
        final List<Point> points = StatsController.points(range(date, date), Interval.HOUR, PAGEVIEWS, List.of(),
                LATER);

        // THEN
        assertThat(points).as("hours of %s", date).hasSize(hours);
        assertThat(points).as("an hour apart").allSatisfy(point -> assertThat(
                (point.start().getEpochSecond() - points.getFirst().start().getEpochSecond()) % 3600).isZero());
    }

    @Test
    void shouldEndHoursAtNow() {
        // WHEN
        final List<Point> points = StatsController.points(range("2026-12-01", "2026-12-02"), Interval.HOUR,
                PAGEVIEWS, List.of(), berlin("2026-12-02T10:00"));

        // THEN
        assertThat(points).as("hours up to the current one").hasSize(24 + 11);
        assertThat(points.getLast().start()).as("current hour").isEqualTo(berlin("2026-12-02T10:00"));
    }

    @Test
    void shouldReturnNoHoursBeforeTheRangeStarts() {
        // WHEN
        final List<Point> points = StatsController.points(range("2026-12-01", "2026-12-01"), Interval.HOUR,
                PAGEVIEWS, List.of(), berlin("2026-11-30T23:59"));

        // THEN
        assertThat(points).as("hours").isEmpty();
    }
}

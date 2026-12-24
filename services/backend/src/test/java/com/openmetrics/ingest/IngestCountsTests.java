package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;

/** {@link IngestCounts} without a database: counts add up per UTC day, and a failed write is kept for the next. */
class IngestCountsTests {

    private static final EventSource SOURCE = new EventSource(UUID.fromString("0193b9e2-0000-7000-8000-000000000001"),
            UUID.fromString("0193b9e2-0000-7000-8000-000000000002"),
            UUID.fromString("0193b9e2-0000-7000-8000-000000000003"), "production", "Europe/Berlin");

    /** Records the rows of each batch; fails while {@link #failing} is set. */
    private static final class Database extends JdbcTemplate {

        private final List<List<? extends Object[]>> batches = new ArrayList<>();

        private boolean failing;

        @Override
        public int[] batchUpdate(final String sql, final List<? extends Object[]> rows) {
            if (failing) {
                throw new DataAccessResourceFailureException("PostgreSQL is down");
            }
            batches.add(rows);
            return new int[rows.size()];
        }

        List<List<Object>> rows() {
            return batches.stream().<Object[]>flatMap(List::stream).map(row -> List.<Object>of(row[2].toString(), row[4], row[5],
                    row[6], row[7])).toList();
        }
    }

    @Test
    void shouldAddUpTheCountsOfADayByItsUtcDate() {
        // GIVEN
        final Database database = new Database();
        final IngestCounts counts = new IngestCounts(database, new SimpleMeterRegistry());

        // WHEN: two requests late on the 17th in UTC (already the 18th in Berlin), one on the 18th, one with nothing
        counts.count(SOURCE, Instant.parse("2026-12-17T23:00:00Z"), new IngestCounts.Counts(2, 1, 0, 1));
        counts.count(SOURCE, Instant.parse("2026-12-17T23:59:59Z"), new IngestCounts.Counts(1, 0, 3, 0));
        counts.count(SOURCE, Instant.parse("2026-12-18T00:00:00Z"), new IngestCounts.Counts(0, 0, 0, 2));
        counts.count(SOURCE, Instant.parse("2026-12-18T00:00:01Z"), new IngestCounts.Counts(0, 0, 0, 0));
        counts.flush();

        // THEN
        assertThat(database.rows()).containsExactlyInAnyOrder(List.of("2026-12-17", 3L, 1L, 3L, 1L),
                List.of("2026-12-18", 0L, 0L, 0L, 2L));
        counts.flush();
        assertThat(database.batches).as("batches; nothing new to write the second time").hasSize(1);
    }

    @Test
    void shouldKeepTheCountsOfAFailedWriteForTheNextFlush() {
        // GIVEN
        final Database database = new Database();
        final IngestCounts counts = new IngestCounts(database, new SimpleMeterRegistry());
        counts.count(SOURCE, Instant.parse("2026-12-17T10:00:00Z"), new IngestCounts.Counts(2, 0, 0, 0));
        database.failing = true;
        counts.flush();

        // WHEN
        counts.count(SOURCE, Instant.parse("2026-12-17T11:00:00Z"), new IngestCounts.Counts(1, 0, 0, 0));
        database.failing = false;
        counts.flush();

        // THEN
        assertThat(database.rows()).containsExactly(List.of("2026-12-17", 3L, 0L, 0L, 0L));
    }
}

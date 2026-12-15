package com.openelements.openmetrics.stats;

import com.openelements.openmetrics.ClickHouse;
import com.openelements.openmetrics.OnlyInRoles;
import com.openelements.openmetrics.Role;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Whether accepted events arrive for a site's {@code production} environment: the first and last receive time and
 * the events of the last 24 hours, from ClickHouse's {@code events} table (which holds only accepted events).
 */
@Repository
@OnlyInRoles(Role.APP)
class InstallationStatus {

    private static final String ENVIRONMENT = "production";

    private final JdbcTemplate clickHouse;

    InstallationStatus(@ClickHouse final DataSource clickHouse) {
        this.clickHouse = new JdbcTemplate(Objects.requireNonNull(clickHouse, "clickHouse must not be null"));
    }

    /** What arrived for the site. */
    record Received(long total, @Nullable Instant firstEventAt, @Nullable Instant lastEventAt, long lastDay) {
    }

    Received of(final UUID siteId) {
        return Objects.requireNonNull(clickHouse.queryForObject("""
                SELECT count() AS total, toUnixTimestamp64Milli(min(received_at)) AS first_event_at,
                       toUnixTimestamp64Milli(max(received_at)) AS last_event_at,
                       countIf(received_at > now64(3) - INTERVAL 24 HOUR) AS last_day
                FROM events WHERE site_id = ? AND environment = ?
                """, (row, number) -> {
            final long total = row.getLong("total");
            // Epoch milliseconds: the driver would read a DateTime64 in the JVM's timezone.
            return new Received(total, total == 0 ? null : Instant.ofEpochMilli(row.getLong("first_event_at")),
                    total == 0 ? null : Instant.ofEpochMilli(row.getLong("last_event_at")), row.getLong("last_day"));
        }, siteId, ENVIRONMENT));
    }
}

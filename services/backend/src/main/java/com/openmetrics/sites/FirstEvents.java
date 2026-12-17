package com.openmetrics.sites;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * When a site received its first accepted event ({@code environments.first_event_at}, set by the database when ingest
 * catalogues the site's first event name, see {@code V14__add_environments_first_event_at.sql}). It is the basis of
 * the time to first event and the activation rate (docs/ARCHITECTURE.md section 14.2) and outlives the events'
 * retention.
 */
@Service
@OnlyInRoles(Role.APP)
public class FirstEvents {

    private final JdbcTemplate jdbc;

    FirstEvents(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /**
     * When the site's {@code production} environment received its first accepted event.
     *
     * @param siteId the site
     * @return the time, or empty if none is recorded
     */
    public Optional<Instant> of(final UUID siteId) {
        Objects.requireNonNull(siteId, "siteId must not be null");
        return jdbc.query("""
                SELECT first_event_at FROM environments
                WHERE site_id = ? AND name = 'production' AND first_event_at IS NOT NULL
                """, (row, number) -> row.getTimestamp("first_event_at").toInstant(), siteId).stream().findFirst();
    }
}

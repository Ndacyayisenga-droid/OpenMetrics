package com.openmetrics.privacy;

import com.openmetrics.ClickHouse;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * A site's rows in ClickHouse: the raw events, the daily rollup, the sessions and their staging tables. One
 * {@code DELETE} mutation per table covers every site of a run, because a mutation rewrites the table's data parts
 * (section 9.2: batched once a day). Mutations run in the background; the store is {@link #busy()} until ClickHouse has finished them
 * ({@code system.mutations}), and only then are the remaining rows counted.
 */
@Component
@OnlyInRoles(Role.WORKER)
class ClickHouseSiteData implements SiteDataStore {

    /** Every ClickHouse table with site data. A new table is added here in the migration's change (ADR 015). */
    static final List<String> TABLES = List.of("events", "events_daily", "events_daily_staging", "sessions",
            "sessions_staging", "breakdowns_daily", "breakdowns_daily_staging", "ingest_diagnostics");

    private final JdbcTemplate clickHouse;

    ClickHouseSiteData(@ClickHouse final DataSource clickHouse) {
        this.clickHouse = new JdbcTemplate(Objects.requireNonNull(clickHouse, "clickHouse must not be null"));
    }

    @Override
    public String name() {
        return "clickhouse";
    }

    @Override
    public void delete(final List<DeletionRequest> requests) {
        // Literals, not parameters: ALTER statements take no bound values. UUID.toString() is only hex digits and
        // dashes, so nothing from outside reaches the statement.
        final String sites = requests.stream()
                .map(request -> "toUUID('" + Objects.requireNonNull(request.siteId(), "a site deletion request has a site") + "')")
                .collect(Collectors.joining(", "));
        for (final String table : TABLES) {
            clickHouse.execute("ALTER TABLE " + table + " DELETE WHERE site_id IN (" + sites + ")");
        }
    }

    /** Unfinished mutations on the site tables; a failing one counts too, the verification then finds its rows. */
    @Override
    public boolean busy() {
        return Boolean.TRUE.equals(clickHouse.queryForObject("""
                SELECT count() > 0 FROM system.mutations
                WHERE database = currentDatabase() AND table IN (%s)
                  AND NOT is_done AND latest_fail_reason = ''
                """.formatted(TABLES.stream().map(table -> "'" + table + "'").collect(Collectors.joining(", "))),
                Boolean.class));
    }

    @Override
    public boolean holdsData(final DeletionRequest request) {
        final String site = Objects.requireNonNull(request.siteId(), "a site deletion request has a site").toString();
        return TABLES.stream().anyMatch(table -> Boolean.TRUE.equals(clickHouse.queryForObject(
                "SELECT count() > 0 FROM " + table + " WHERE site_id = toUUID(?)", Boolean.class, site)));
    }
}

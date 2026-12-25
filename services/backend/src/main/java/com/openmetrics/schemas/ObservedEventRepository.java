package com.openmetrics.schemas;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Reads the observed-properties catalogue ({@code observed_event_names} and {@code observed_properties}, recorded by
 * ingest; docs/ARCHITECTURE.md section 7.2, D12) of a site, across its environments or of one.
 */
@Repository
@OnlyInRoles(Role.APP)
class ObservedEventRepository {

    private final JdbcTemplate jdbc;

    ObservedEventRepository(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /**
     * An event name with when it was first and last seen and how many paths were seen with it.
     *
     * @param eventName the name
     * @param firstSeenAt first seen
     * @param lastSeenAt last seen
     * @param propertyCount distinct property paths
     */
    record Name(String eventName, Instant firstSeenAt, Instant lastSeenAt, int propertyCount) {
    }

    /**
     * A property path with the types seen and when it was first and last seen.
     *
     * @param path the path
     * @param types the types, as the API names them, in the order of {@link #TYPE_ORDER}
     * @param firstSeenAt first seen
     * @param lastSeenAt last seen
     */
    record Property(String path, List<String> types, Instant firstSeenAt, Instant lastSeenAt) {
    }

    /**
     * An event name with its properties.
     *
     * @param name the name and when it was seen
     * @param properties its properties, by path
     */
    record Observed(Name name, List<Property> properties) {
    }

    /** The order types are listed in, as in the contract's {@code ObservedPropertyType}. */
    static final List<String> TYPE_ORDER = List.of("string", "integer", "decimal", "boolean", "null", "string[]",
            "integer[]", "decimal[]", "boolean[]");

    /**
     * Lists the event names of a site, by name in byte order.
     *
     * @param siteId the site
     * @param environment only this environment's, or {@code null} for every environment
     * @return the names
     */
    List<Name> names(final UUID siteId, final @Nullable String environment) {
        return jdbc.query("""
                SELECT n.event_name, min(n.first_seen_at) AS first_seen_at, max(n.last_seen_at) AS last_seen_at,
                       (SELECT count(DISTINCT p.path) FROM observed_properties p
                        JOIN environments pe ON pe.id = p.environment_id
                        WHERE pe.site_id = ? AND (?::text IS NULL OR pe.name = ?) AND p.event_name = n.event_name)
                           AS property_count
                FROM observed_event_names n JOIN environments e ON e.id = n.environment_id
                WHERE e.site_id = ? AND (?::text IS NULL OR e.name = ?)
                GROUP BY n.event_name
                ORDER BY n.event_name COLLATE "C"
                """, (row, number) -> new Name(row.getString("event_name"),
                        row.getTimestamp("first_seen_at").toInstant(), row.getTimestamp("last_seen_at").toInstant(),
                        row.getInt("property_count")),
                siteId, environment, environment, siteId, environment, environment);
    }

    /**
     * Returns an event name of a site with its properties, by path in byte order.
     *
     * @param siteId the site
     * @param environment only this environment's, or {@code null} for every environment
     * @param eventName the name
     * @return the name and its properties, or empty if the site never sent it
     */
    Optional<Observed> event(final UUID siteId, final @Nullable String environment, final String eventName) {
        final List<Name> names = jdbc.query("""
                SELECT min(n.first_seen_at) AS first_seen_at, max(n.last_seen_at) AS last_seen_at
                FROM observed_event_names n JOIN environments e ON e.id = n.environment_id
                WHERE e.site_id = ? AND (?::text IS NULL OR e.name = ?) AND n.event_name = ?
                HAVING count(*) > 0
                """, (row, number) -> new Name(eventName, row.getTimestamp("first_seen_at").toInstant(),
                        row.getTimestamp("last_seen_at").toInstant(), 0),
                siteId, environment, environment, eventName);
        if (names.isEmpty()) {
            return Optional.empty();
        }
        final Map<String, PathRows> paths = new LinkedHashMap<>();
        jdbc.query("""
                SELECT p.path, p.type, min(p.first_seen_at) AS first_seen_at, max(p.last_seen_at) AS last_seen_at
                FROM observed_properties p JOIN environments e ON e.id = p.environment_id
                WHERE e.site_id = ? AND (?::text IS NULL OR e.name = ?) AND p.event_name = ?
                GROUP BY p.path, p.type
                ORDER BY p.path COLLATE "C"
                """, row -> {
                    paths.computeIfAbsent(row.getString("path"), ignored -> new PathRows()).add(row.getString("type"),
                            row.getTimestamp("first_seen_at").toInstant(),
                            row.getTimestamp("last_seen_at").toInstant());
                }, siteId, environment, environment, eventName);
        final List<Property> properties = new ArrayList<>();
        paths.forEach((path, rows) -> properties.add(rows.property(path)));
        final Name name = names.getFirst();
        return Optional.of(new Observed(new Name(eventName, name.firstSeenAt(), name.lastSeenAt(), properties.size()),
                List.copyOf(properties)));
    }

    /** The rows of one path, one per type. */
    private static final class PathRows {

        private final List<String> types = new ArrayList<>();

        private @Nullable Instant first;

        private @Nullable Instant last;

        private void add(final String type, final Instant firstSeenAt, final Instant lastSeenAt) {
            types.add(type);
            first = first == null || firstSeenAt.isBefore(first) ? firstSeenAt : first;
            last = last == null || lastSeenAt.isAfter(last) ? lastSeenAt : last;
        }

        private Property property(final String path) {
            final List<String> ordered = types.stream().sorted((a, b) -> TYPE_ORDER.indexOf(a) - TYPE_ORDER.indexOf(b))
                    .toList();
            return new Property(path, ordered, Objects.requireNonNull(first), Objects.requireNonNull(last));
        }
    }
}

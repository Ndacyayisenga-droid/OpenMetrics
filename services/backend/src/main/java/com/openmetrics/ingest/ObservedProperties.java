package com.openmetrics.ingest;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import jakarta.annotation.PreDestroy;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The observed-properties catalogue (docs/ARCHITECTURE.md section 7.2, D12): which event names, and which property
 * paths with which types, each environment sends, in {@code observed_event_names} and {@code observed_properties}.
 * Stored events are collected in memory and written every {@value #FLUSH_SECONDS} seconds (and on shutdown) as
 * upserts that keep the first and move the last seen time.
 *
 * <p>It also enforces the per-site limits: at most {@value #MAX_EVENT_NAMES} distinct event names and
 * {@value #MAX_PROPERTY_PATHS} distinct property paths. An event that would add a name or paths beyond them is
 * rejected. The known names and paths of a site are read from PostgreSQL and kept for a minute, together with those
 * admitted here since; instances do not see each other's new names within that minute, so with several instances a
 * site can go slightly over a limit.
 */
@Component
class ObservedProperties {

    static final int MAX_EVENT_NAMES = 500;

    static final int MAX_PROPERTY_PATHS = 2_000;

    static final int FLUSH_SECONDS = 10;

    private static final Logger LOG = LoggerFactory.getLogger(ObservedProperties.class);

    /** Why an event is refused. */
    enum Limit {

        /** The event would add an event name beyond the limit. */
        EVENT_NAMES("event_name_limit", "name",
                "The site already has " + MAX_EVENT_NAMES + " distinct event names; events with a new name are "
                        + "refused."),

        /** The event would add property paths beyond the limit. */
        PROPERTY_PATHS("property_limit_site", "properties",
                "The site already has " + MAX_PROPERTY_PATHS + " distinct property paths; events with a new path "
                        + "are refused.");

        private final String code;

        private final String member;

        private final String detail;

        Limit(final String code, final String member, final String detail) {
            this.code = code;
            this.member = member;
            this.detail = detail;
        }

        String code() {
            return code;
        }

        /** The member of the event the issue points to. */
        String member() {
            return member;
        }

        String detail() {
            return detail;
        }
    }

    private record Name(UUID siteId, UUID environmentId, String eventName) {
    }

    private record Property(UUID siteId, UUID environmentId, String eventName, String path, String type) {
    }

    /** When something was first and last seen since the last flush. */
    private record Seen(Instant first, Instant last) {

        Seen merge(final Seen other) {
            return new Seen(first.isBefore(other.first) ? first : other.first,
                    last.isAfter(other.last) ? last : other.last);
        }
    }

    /**
     * The event names and property paths of a site.
     *
     * @param names the event names
     * @param paths the property paths
     */
    record Site(Set<String> names, Set<String> paths) {
    }

    private final JdbcTemplate jdbc;

    private final int maxEventNames;

    private final int maxPropertyPaths;

    /** Known from PostgreSQL or admitted here; each value is guarded by itself. */
    private final LoadingCache<UUID, Site> known;

    private final Map<Name, Seen> names = new ConcurrentHashMap<>();

    private final Map<Property, Seen> properties = new ConcurrentHashMap<>();

    @Autowired
    ObservedProperties(final JdbcTemplate jdbc) {
        this(jdbc, siteId -> stored(jdbc, siteId), MAX_EVENT_NAMES, MAX_PROPERTY_PATHS);
    }

    /**
     * Creates the catalogue.
     *
     * @param jdbc where it is written
     * @param stored reads what PostgreSQL knows of a site
     * @param maxEventNames the limit of distinct event names per site
     * @param maxPropertyPaths the limit of distinct property paths per site
     */
    ObservedProperties(final JdbcTemplate jdbc, final Function<UUID, Site> stored, final int maxEventNames,
            final int maxPropertyPaths) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        Objects.requireNonNull(stored, "stored must not be null");
        this.maxEventNames = maxEventNames;
        this.maxPropertyPaths = maxPropertyPaths;
        this.known = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofMinutes(1))
                .maximumSize(10_000)
                .build(siteId -> withRecorded(siteId, stored.apply(siteId)));
    }

    /**
     * Checks an event against the site's limits, and counts its new name and paths as known if it passes.
     *
     * @param siteId the site
     * @param event an event that passed validation
     * @return the limit it breaks, or {@code null}
     * @throws DataAccessException if the site's catalogue cannot be read
     */
    @Nullable Limit admit(final UUID siteId, final ValidatedEvent event) {
        final Site site = known.get(siteId);
        synchronized (site) {
            final boolean newName = !site.names().contains(event.name());
            if (newName && site.names().size() >= maxEventNames) {
                return Limit.EVENT_NAMES;
            }
            final Set<String> newPaths = new HashSet<>(event.properties().types().keySet());
            newPaths.removeAll(site.paths());
            if (!newPaths.isEmpty() && site.paths().size() + newPaths.size() > maxPropertyPaths) {
                return Limit.PROPERTY_PATHS;
            }
            site.names().add(event.name());
            site.paths().addAll(newPaths);
            return null;
        }
    }

    /**
     * Records stored events, to be written at the next flush.
     *
     * @param source the site and environment
     * @param events the stored events
     */
    void record(final EventSource source, final List<ValidatedEvent> events) {
        for (final ValidatedEvent event : events) {
            final Seen seen = new Seen(event.receivedAt(), event.receivedAt());
            names.merge(new Name(source.siteId(), source.environmentId(), event.name()), seen, Seen::merge);
            event.properties().types().forEach((path, type) -> properties.merge(
                    new Property(source.siteId(), source.environmentId(), event.name(), path, type), seen,
                    Seen::merge));
        }
    }

    /** Writes what was recorded since the last flush; on failure it is kept for the next one. */
    @Scheduled(fixedDelay = FLUSH_SECONDS * 1000L)
    @PreDestroy
    void flush() {
        final Map<Name, Seen> flushedNames = drain(names);
        final Map<Property, Seen> flushedProperties = drain(properties);
        try {
            upsert("""
                    INSERT INTO observed_event_names (environment_id, event_name, first_seen_at, last_seen_at)
                    SELECT ?, ?, ?, ? WHERE EXISTS (SELECT 1 FROM environments WHERE id = ?)
                    ON CONFLICT (environment_id, event_name) DO UPDATE
                    SET last_seen_at = GREATEST(observed_event_names.last_seen_at, EXCLUDED.last_seen_at)
                    """, flushedNames, (name, seen) -> new Object[] {name.environmentId(), name.eventName(),
                        Timestamp.from(seen.first()), Timestamp.from(seen.last()), name.environmentId()});
            upsert("""
                    INSERT INTO observed_properties
                        (environment_id, event_name, path, type, first_seen_at, last_seen_at)
                    SELECT ?, ?, ?, ?, ?, ? WHERE EXISTS (SELECT 1 FROM environments WHERE id = ?)
                    ON CONFLICT (environment_id, event_name, path, type) DO UPDATE
                    SET last_seen_at = GREATEST(observed_properties.last_seen_at, EXCLUDED.last_seen_at)
                    """, flushedProperties, (property, seen) -> new Object[] {property.environmentId(),
                        property.eventName(), property.path(), property.type(), Timestamp.from(seen.first()),
                        Timestamp.from(seen.last()), property.environmentId()});
        } catch (final DataAccessException exception) {
            flushedNames.forEach((name, seen) -> names.merge(name, seen, Seen::merge));
            flushedProperties.forEach((property, seen) -> properties.merge(property, seen, Seen::merge));
            LOG.warn("The observed-properties catalogue could not be written; retrying at the next flush", exception);
        }
    }

    private <K> void upsert(final String sql, final Map<K, Seen> rows, final BiFunction<K, Seen, Object[]> values) {
        if (!rows.isEmpty()) {
            jdbc.batchUpdate(sql, rows.entrySet().stream()
                    .map(row -> values.apply(row.getKey(), row.getValue())).toList());
        }
    }

    private static <K> Map<K, Seen> drain(final Map<K, Seen> pending) {
        final Map<K, Seen> drained = new ConcurrentHashMap<>();
        for (final K key : List.copyOf(pending.keySet())) {
            final @Nullable Seen seen = pending.remove(key);
            if (seen != null) {
                drained.put(key, seen);
            }
        }
        return drained;
    }

    private static Site stored(final JdbcTemplate jdbc, final UUID siteId) {
        return new Site(Set.copyOf(jdbc.queryForList("""
                SELECT DISTINCT n.event_name FROM observed_event_names n JOIN environments e ON e.id = n.environment_id
                WHERE e.site_id = ?
                """, String.class, siteId)), Set.copyOf(jdbc.queryForList("""
                SELECT DISTINCT p.path FROM observed_properties p JOIN environments e ON e.id = p.environment_id
                WHERE e.site_id = ?
                """, String.class, siteId)));
    }

    /** What PostgreSQL knows of a site, and what was recorded here but not written yet. */
    private Site withRecorded(final UUID siteId, final Site stored) {
        final Site site = new Site(ConcurrentHashMap.newKeySet(), ConcurrentHashMap.newKeySet());
        site.names().addAll(stored.names());
        site.paths().addAll(stored.paths());
        names.keySet().stream().filter(name -> name.siteId().equals(siteId))
                .forEach(name -> site.names().add(name.eventName()));
        properties.keySet().stream().filter(property -> property.siteId().equals(siteId))
                .forEach(property -> site.paths().add(property.path()));
        return site;
    }
}

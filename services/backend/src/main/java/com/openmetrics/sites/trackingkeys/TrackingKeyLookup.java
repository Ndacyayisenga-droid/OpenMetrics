package com.openmetrics.sites.trackingkeys;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Resolves public tracking keys for ingest (docs/ARCHITECTURE.md sections 5.3 and 10.2). Reads PostgreSQL on every
 * call; ingest puts a short-lived cache in front of it, so a rotated or disabled key stops working within that
 * cache's lifetime.
 *
 * <p>A key works while it is its environment's current key ({@code expires_at} null) or a previous key in its grace
 * period ({@code expires_at} in the future), and its site is not being deleted. A key of a suspended site still
 * resolves, marked {@link ResolvedTrackingKey#suspended()}, so ingest can say why it refuses the events. A tracking
 * key is an identifier, never a credential: it can only be resolved here, and every Management and Stats endpoint
 * refuses it.
 */
@Service
public class TrackingKeyLookup {

    private final JdbcTemplate jdbc;

    TrackingKeyLookup(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /**
     * Resolves a tracking key.
     *
     * @param key the key sent by the tracker, for example {@code om_pk_...}
     * @return what the key stands for, or empty if it is unknown, expired, rotated out or its site is being deleted
     */
    public Optional<ResolvedTrackingKey> resolve(final String key) {
        Objects.requireNonNull(key, "key must not be null");
        final List<ResolvedTrackingKey> resolved = jdbc.query("""
                SELECT s.organization_id, s.id AS site_id, e.id AS environment_id, e.name AS environment, e.validation_mode, s.personal_data_guard, s.timezone,
                       s.excluded_paths, s.excluded_ip_ranges, s.respect_dnt, s.location_precision,
                       array(SELECT h.hostname FROM site_hostnames h WHERE h.site_id = s.id) AS hostnames,
                       EXISTS (SELECT 1 FROM suspensions u
                               WHERE u.organization_id = s.organization_id AND u.lifted_at IS NULL
                                 AND (u.site_id IS NULL OR u.site_id = s.id)) AS suspended
                FROM tracking_keys k
                JOIN environments e ON e.id = k.environment_id
                JOIN sites s ON s.id = e.site_id
                WHERE k.key = ? AND (k.expires_at IS NULL OR k.expires_at > now()) AND s.status = 'active'
                """, (row, rowNumber) -> new ResolvedTrackingKey(
                        row.getObject("organization_id", UUID.class),
                        row.getObject("site_id", UUID.class),
                        row.getObject("environment_id", UUID.class),
                        row.getString("environment"),
                        new HashSet<>(List.of((String[]) row.getArray("hostnames").getArray())),
                        row.getString("timezone"),
                        ValidationMode.fromApiName(row.getString("validation_mode")),
                        PersonalDataGuard.fromApiName(row.getString("personal_data_guard")),
                        Exclusions.of(List.of((String[]) row.getArray("excluded_paths").getArray()),
                                List.of((String[]) row.getArray("excluded_ip_ranges").getArray())).matcher(),
                        row.getBoolean("respect_dnt"),
                        LocationPrecision.fromApiName(row.getString("location_precision")),
                        row.getBoolean("suspended")), key);
        return resolved.stream().findFirst();
    }
}

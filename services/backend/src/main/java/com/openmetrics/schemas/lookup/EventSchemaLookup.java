package com.openmetrics.schemas.lookup;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.cfg.JsonNodeFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads event schemas for ingest's validation (docs/ARCHITECTURE.md feature D3). Reads PostgreSQL on every call;
 * ingest puts a short-lived cache in front of it, so a changed schema applies within that cache's lifetime.
 */
@Service
public class EventSchemaLookup {

    /** Reads allowed numbers exactly, as they are stored. */
    private static final ObjectReader JSON = JsonMapper.builder().build().reader()
            .with(JsonNodeFeature.USE_BIG_DECIMAL_FOR_FLOATS);

    private final JdbcTemplate jdbc;

    EventSchemaLookup(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /**
     * Returns one version of an event's schema.
     *
     * @param siteId the site
     * @param eventName the event name
     * @param version the version, or {@code null} for the latest
     * @return the schema's rules, or empty if the event has no schema or no such version
     */
    public Optional<SchemaRules> find(final UUID siteId, final String eventName, final @Nullable Integer version) {
        Objects.requireNonNull(siteId, "siteId must not be null");
        Objects.requireNonNull(eventName, "eventName must not be null");
        final List<Row> rows = jdbc.query("""
                SELECT d.version, p.path, p.type, p.required, p.allowed_values::text AS allowed_values
                FROM event_definitions d
                LEFT JOIN event_property_definitions p ON p.definition_id = d.id
                WHERE d.site_id = ? AND d.event_name = ?
                  AND d.version = coalesce(?, (SELECT max(version) FROM event_definitions
                                               WHERE site_id = ? AND event_name = ?))
                ORDER BY p.path COLLATE "C"
                """, (row, rowNumber) -> new Row(row.getInt("version"), row.getString("path"), row.getString("type"),
                        row.getBoolean("required"), row.getString("allowed_values")),
                siteId, eventName, version, siteId, eventName);
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        final List<PropertyRule> properties = new ArrayList<>();
        for (final Row row : rows) {
            // A schema without properties has one row without a path.
            if (row.path() != null && row.type() != null) {
                properties.add(new PropertyRule(row.path(), row.type(), row.required(),
                        allowedValues(row.allowedValues())));
            }
        }
        return Optional.of(new SchemaRules(rows.getFirst().version(), properties));
    }

    private static @Nullable Set<String> allowedValues(final @Nullable String json) {
        if (json == null) {
            return null;
        }
        final Set<String> values = new LinkedHashSet<>();
        for (final JsonNode value : JSON.readTree(json)) {
            values.add(value.isNumber() ? PropertyRule.canonical(value.decimalValue()) : value.asString());
        }
        return values;
    }

    private record Row(int version, @Nullable String path, @Nullable String type, boolean required,
            @Nullable String allowedValues) {
    }
}

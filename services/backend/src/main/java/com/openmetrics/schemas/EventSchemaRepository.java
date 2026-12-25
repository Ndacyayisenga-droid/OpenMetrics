package com.openmetrics.schemas;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Event schemas in PostgreSQL ({@code event_definitions}, one row per version, and {@code event_property_definitions}).
 * Every read and write names the site, which the caller has authorized, so a schema of another site is never found.
 */
@Repository
@OnlyInRoles(Role.APP)
class EventSchemaRepository {

    private static final String COLUMNS = "id, event_name, version, description, created_at";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final JdbcTemplate jdbc;

    private final NamedParameterJdbcTemplate named;

    EventSchemaRepository(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.named = new NamedParameterJdbcTemplate(jdbc);
    }

    /**
     * Locks the site's schemas for the rest of the transaction, so concurrent changes count schemas and number
     * versions one after another.
     *
     * @param siteId the site
     */
    void lock(final UUID siteId) {
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", row -> { }, "event-schemas:" + siteId);
    }

    /**
     * Returns how many event names of the site have a schema.
     *
     * @param siteId the site
     * @return the number of schemas
     */
    int count(final UUID siteId) {
        return Objects.requireNonNull(jdbc.queryForObject(
                "SELECT count(DISTINCT event_name) FROM event_definitions WHERE site_id = ?", Integer.class, siteId));
    }

    /**
     * Returns the latest version number of an event's schema.
     *
     * @param siteId the site
     * @param eventName the event name
     * @return the number, or empty if the event has no schema
     */
    Optional<Integer> latestVersion(final UUID siteId, final String eventName) {
        return Optional.ofNullable(jdbc.queryForObject(
                "SELECT max(version) FROM event_definitions WHERE site_id = ? AND event_name = ?", Integer.class,
                siteId, eventName));
    }

    /**
     * Stores a version of an event's schema.
     *
     * @param siteId the site
     * @param eventName the event name
     * @param version the version number, not yet used for this event
     * @param description what the event means, or {@code null}
     * @param properties the properties, each path once
     * @param userId the user who made the version
     * @return the stored version
     */
    StoredEventSchema insert(final UUID siteId, final String eventName, final int version,
            final @Nullable String description, final List<PropertySpec> properties, final UUID userId) {
        final UUID id = Objects.requireNonNull(jdbc.queryForObject("""
                INSERT INTO event_definitions (site_id, event_name, version, description, created_by)
                VALUES (?, ?, ?, ?, ?) RETURNING id
                """, UUID.class, siteId, eventName, version, description, userId));
        for (final PropertySpec property : properties) {
            jdbc.update("""
                    INSERT INTO event_property_definitions (definition_id, path, type, required, allowed_values, description)
                    VALUES (?, ?, ?, ?, ?::jsonb, ?)
                    """, id, property.path(), property.type().apiName(), property.required(),
                    allowedValuesJson(property.allowedValues()), property.description());
        }
        return find(siteId, eventName, version).orElseThrow();
    }

    /**
     * Returns a version of an event's schema.
     *
     * @param siteId the site
     * @param eventName the event name
     * @param version the version number
     * @return the version, or empty
     */
    Optional<StoredEventSchema> find(final UUID siteId, final String eventName, final int version) {
        return withProperties(jdbc.query("SELECT " + COLUMNS
                + " FROM event_definitions WHERE site_id = ? AND event_name = ? AND version = ?",
                EventSchemaRepository::definition, siteId, eventName, version)).stream().findFirst();
    }

    /**
     * Returns the latest version of an event's schema.
     *
     * @param siteId the site
     * @param eventName the event name
     * @return the version, or empty if the event has no schema
     */
    Optional<StoredEventSchema> latest(final UUID siteId, final String eventName) {
        return withProperties(jdbc.query("SELECT " + COLUMNS + """
                 FROM event_definitions WHERE site_id = ? AND event_name = ?
                ORDER BY version DESC LIMIT 1
                """, EventSchemaRepository::definition, siteId, eventName)).stream().findFirst();
    }

    /**
     * Returns the latest version of each of the site's schemas, sorted by event name (byte order), starting after
     * the schema of a version. If {@code afterId} is not a version of the site (any more), the subquery finds no event
     * name and the result is empty.
     *
     * @param siteId the site
     * @param afterId a version of the last schema of the previous page, or {@code null} for the first page
     * @param limit the maximum number of schemas
     * @return the latest versions
     */
    List<StoredEventSchema> listLatest(final UUID siteId, final @Nullable UUID afterId, final int limit) {
        final String after = afterId == null ? "" : """
                  AND event_name COLLATE "C" > (SELECT a.event_name FROM event_definitions a
                                                WHERE a.id = :after AND a.site_id = :site)
                """;
        final Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("site", siteId);
        parameters.put("limit", limit);
        if (afterId != null) {
            parameters.put("after", afterId);
        }
        return withProperties(named.query("SELECT DISTINCT ON (event_name COLLATE \"C\") " + COLUMNS
                + " FROM event_definitions WHERE site_id = :site " + after
                + " ORDER BY event_name COLLATE \"C\", version DESC LIMIT :limit",
                parameters, EventSchemaRepository::definition));
    }

    /**
     * Returns the versions of an event's schema, newest first, starting after a version. If {@code afterId} is not a
     * version of this schema (any more), the result is empty.
     *
     * @param siteId the site
     * @param eventName the event name
     * @param afterId the last version of the previous page, or {@code null} for the first page
     * @param limit the maximum number of versions
     * @return the versions
     */
    List<StoredEventSchema> listVersions(final UUID siteId, final String eventName, final @Nullable UUID afterId,
            final int limit) {
        if (afterId == null) {
            return withProperties(jdbc.query("SELECT " + COLUMNS + """
                     FROM event_definitions WHERE site_id = ? AND event_name = ?
                    ORDER BY version DESC LIMIT ?
                    """, EventSchemaRepository::definition, siteId, eventName, limit));
        }
        return withProperties(jdbc.query("SELECT " + COLUMNS + """
                 FROM event_definitions
                WHERE site_id = ? AND event_name = ?
                  AND version < (SELECT a.version FROM event_definitions a
                                 WHERE a.id = ? AND a.site_id = ? AND a.event_name = ?)
                ORDER BY version DESC LIMIT ?
                """, EventSchemaRepository::definition, siteId, eventName, afterId, siteId, eventName, limit));
    }

    /**
     * Deletes an event's schema with all its versions.
     *
     * @param siteId the site
     * @param eventName the event name
     * @return whether the event had a schema
     */
    boolean delete(final UUID siteId, final String eventName) {
        return jdbc.update("DELETE FROM event_definitions WHERE site_id = ? AND event_name = ?", siteId,
                eventName) > 0;
    }

    /** Adds their properties, sorted by path, to the versions. */
    private List<StoredEventSchema> withProperties(final List<StoredEventSchema> definitions) {
        if (definitions.isEmpty()) {
            return definitions;
        }
        final Map<UUID, List<PropertySpec>> properties = new LinkedHashMap<>();
        definitions.forEach(definition -> properties.put(definition.id(), new ArrayList<>()));
        named.query("""
                SELECT definition_id, path, type, required, allowed_values::text AS allowed_values, description
                FROM event_property_definitions WHERE definition_id IN (:ids) ORDER BY path COLLATE "C"
                """, Map.of("ids", properties.keySet()), (ResultSet row) -> {
                    final ValueType type = ValueType.fromApiName(row.getString("type"));
                    properties.get(row.getObject("definition_id", UUID.class)).add(new PropertySpec(
                            row.getString("path"), type, row.getBoolean("required"),
                            allowedValues(type, row.getString("allowed_values")), row.getString("description")));
                });
        return definitions.stream().map(definition -> new StoredEventSchema(definition.id(), definition.eventName(),
                definition.version(), definition.description(), properties.get(definition.id()),
                definition.createdAt())).toList();
    }

    private static StoredEventSchema definition(final ResultSet row, final int rowNumber) throws SQLException {
        return new StoredEventSchema(row.getObject("id", UUID.class), row.getString("event_name"),
                row.getInt("version"), row.getString("description"), List.of(),
                row.getTimestamp("created_at").toInstant());
    }

    private static @Nullable String allowedValuesJson(final @Nullable List<Object> values) {
        if (values == null) {
            return null;
        }
        final ArrayNode array = JsonNodeFactory.instance.arrayNode();
        for (final Object value : values) {
            switch (value) {
                case String text -> array.add(text);
                case Long number -> array.add(number);
                case BigDecimal number -> array.add(number);
                default -> throw new IllegalArgumentException("Not an allowed value: " + value.getClass());
            }
        }
        return JSON.writeValueAsString(array);
    }

    private static @Nullable List<Object> allowedValues(final ValueType type, final @Nullable String json) {
        if (json == null) {
            return null;
        }
        final List<Object> values = new ArrayList<>();
        for (final JsonNode node : JSON.readTree(json)) {
            values.add(switch (type.element()) {
                case STRING -> node.asString();
                case INTEGER -> node.longValue();
                default -> node.decimalValue();
            });
        }
        return values;
    }
}

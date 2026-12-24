package com.openmetrics.stats;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Funnels in PostgreSQL ({@code funnels} and {@code funnel_steps}). Every read and write names the site, which the
 * caller has authorized, so a funnel of another site is never found.
 */
@Repository
@OnlyInRoles(Role.APP)
class FunnelRepository {

    private static final String SELECT = "SELECT f.id, f.name, f.created_by, f.created_at, s.type, s.path,"
            + " s.event_name FROM funnels f JOIN funnel_steps s ON s.funnel_id = f.id";

    private final JdbcTemplate jdbc;

    FunnelRepository(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /**
     * Returns the site's funnels, sorted by name regardless of case.
     *
     * @param siteId the site
     * @return the funnels, each with its steps in order
     */
    List<StoredFunnel> list(final UUID siteId) {
        return funnels(SELECT + " WHERE f.site_id = ? ORDER BY lower(f.name), f.id, s.position", siteId);
    }

    /**
     * Returns a funnel of the site.
     *
     * @param siteId the site
     * @param funnelId the funnel
     * @return the funnel, or empty
     */
    Optional<StoredFunnel> find(final UUID siteId, final UUID funnelId) {
        return funnels(SELECT + " WHERE f.site_id = ? AND f.id = ? ORDER BY s.position", siteId, funnelId).stream()
                .findFirst();
    }

    /**
     * Locks the site's funnels for the rest of the transaction, so concurrent creations count them one after another.
     *
     * @param siteId the site
     */
    void lock(final UUID siteId) {
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", row -> { }, "funnels:" + siteId);
    }

    /**
     * Counts the site's funnels.
     *
     * @param siteId the site
     * @return the number of funnels
     */
    int count(final UUID siteId) {
        return Objects.requireNonNull(jdbc.queryForObject("SELECT count(*) FROM funnels WHERE site_id = ?",
                Integer.class, siteId));
    }

    /**
     * Saves a funnel with its steps. Call it in a transaction.
     *
     * @param siteId the site
     * @param definition the valid definition
     * @param createdBy the user who created it
     * @return the saved funnel
     * @throws org.springframework.dao.DuplicateKeyException if the site has a funnel with this name in any case
     */
    StoredFunnel create(final UUID siteId, final Definition definition, final UUID createdBy) {
        final UUID id = Objects.requireNonNull(jdbc.queryForObject(
                "INSERT INTO funnels (site_id, name, created_by) VALUES (?, ?, ?) RETURNING id", UUID.class, siteId,
                definition.name(), createdBy));
        insertSteps(id, definition.steps());
        return find(siteId, id).orElseThrow();
    }

    /**
     * Replaces a funnel's name and steps. Call it in a transaction.
     *
     * @param siteId the site
     * @param funnelId the funnel
     * @param definition the valid definition
     * @return the changed funnel, or empty if the site has no such funnel
     * @throws org.springframework.dao.DuplicateKeyException if another funnel of the site has this name in any case
     */
    Optional<StoredFunnel> update(final UUID siteId, final UUID funnelId, final Definition definition) {
        if (jdbc.update("UPDATE funnels SET name = ?, updated_at = now() WHERE site_id = ? AND id = ?",
                definition.name(), siteId, funnelId) == 0) {
            return Optional.empty();
        }
        jdbc.update("DELETE FROM funnel_steps WHERE funnel_id = ?", funnelId);
        insertSteps(funnelId, definition.steps());
        return find(siteId, funnelId);
    }

    /**
     * Deletes a funnel of the site, with its steps.
     *
     * @param siteId the site
     * @param funnelId the funnel
     * @return whether it existed
     */
    boolean delete(final UUID siteId, final UUID funnelId) {
        return jdbc.update("DELETE FROM funnels WHERE site_id = ? AND id = ?", siteId, funnelId) > 0;
    }

    private void insertSteps(final UUID funnelId, final List<Step> steps) {
        for (int i = 0; i < steps.size(); i++) {
            final Step step = steps.get(i);
            jdbc.update("INSERT INTO funnel_steps (funnel_id, position, type, path, event_name) VALUES (?, ?, ?, ?, ?)",
                    funnelId, i + 1, step.type().apiName(), step.path(), step.eventName());
        }
    }

    /** The funnels of rows with one step each, in the rows' order. */
    private List<StoredFunnel> funnels(final String sql, final Object... parameters) {
        final Map<UUID, Row> rows = new LinkedHashMap<>();
        jdbc.query(sql, (final ResultSet row) -> {
            final Row funnel = rows.computeIfAbsent(row.getObject("id", UUID.class), id -> row(id, row));
            funnel.steps().add(step(row));
        }, parameters);
        return rows.values().stream().map(row -> new StoredFunnel(row.id(), new Definition(row.name(), row.steps()),
                row.createdBy(), row.createdAt())).toList();
    }

    private static Row row(final UUID id, final ResultSet row) {
        try {
            return new Row(id, row.getString("name"), row.getObject("created_by", UUID.class),
                    row.getTimestamp("created_at").toInstant(), new ArrayList<>());
        } catch (final SQLException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static Step step(final ResultSet row) throws SQLException {
        return new Step(StepType.valueOf(row.getString("type").toUpperCase(Locale.ROOT)), row.getString("path"),
                row.getString("event_name"));
    }

    private record Row(UUID id, String name, @Nullable UUID createdBy, Instant createdAt, List<Step> steps) {
    }

    /** What completes a step. */
    enum StepType {

        /** A pageview of a page that matches the step's path. */
        PAGEVIEW,

        /** A custom event of the step's name. */
        EVENT;

        /** The API and database name: the lower-case constant name. */
        String apiName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * A step of a funnel, as checked by {@link Funnels}.
     *
     * @param type what completes the step
     * @param path the page of a pageview step, else {@code null}
     * @param eventName the custom event of an event step, else {@code null}
     */
    record Step(StepType type, @Nullable String path, @Nullable String eventName) {

        /** Checks that a pageview step has only a path and an event step only an event name. */
        Step {
            Objects.requireNonNull(type, "type must not be null");
            if ((type == StepType.PAGEVIEW) != (path != null) || (type == StepType.PAGEVIEW) == (eventName != null)) {
                throw new IllegalArgumentException("a pageview step has a path, an event step an event name");
            }
        }

        /** The condition an event must meet to complete the step: the same as for a goal of the same kind. */
        Filters.Condition condition() {
            return new GoalRepository.Definition("step",
                    type == StepType.PAGEVIEW ? GoalRepository.Type.PAGEVIEW : GoalRepository.Type.EVENT, path,
                    eventName, GoalRepository.CountBy.VISITS).condition();
        }
    }

    /**
     * The definition of a funnel, as checked by {@link Funnels}.
     *
     * @param name the name, trimmed
     * @param steps the steps in order, 2 to 8
     */
    record Definition(String name, List<Step> steps) {

        /** Copies the steps and checks that no required value is null. */
        Definition {
            Objects.requireNonNull(name, "name must not be null");
            steps = List.copyOf(steps);
        }
    }

    /**
     * A funnel.
     *
     * @param id the funnel
     * @param definition its name and steps
     * @param createdBy the user who created it, or {@code null} if their account was deleted
     * @param createdAt when it was created
     */
    record StoredFunnel(UUID id, Definition definition, @Nullable UUID createdBy, Instant createdAt) {

        /** Checks that no required value is null. */
        StoredFunnel {
            Objects.requireNonNull(id, "id must not be null");
            Objects.requireNonNull(definition, "definition must not be null");
            Objects.requireNonNull(createdAt, "createdAt must not be null");
        }
    }
}

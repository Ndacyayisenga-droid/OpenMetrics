package com.openmetrics.stats;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Goals in PostgreSQL ({@code goals}). Every read and write names the site, which the caller has authorized, so a
 * goal of another site is never found.
 */
@Repository
@OnlyInRoles({Role.APP, Role.WORKER})
class GoalRepository {

    private static final String COLUMNS = "id, name, type, path, event_name, count_by, created_by, created_at";

    private final JdbcTemplate jdbc;

    GoalRepository(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /**
     * Returns the site's goals, sorted by name regardless of case.
     *
     * @param siteId the site
     * @return the goals
     */
    List<StoredGoal> list(final UUID siteId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM goals WHERE site_id = ? ORDER BY lower(name), id",
                GoalRepository::goal, siteId);
    }

    /**
     * Returns a goal of the site.
     *
     * @param siteId the site
     * @param goalId the goal
     * @return the goal, or empty
     */
    Optional<StoredGoal> find(final UUID siteId, final UUID goalId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM goals WHERE site_id = ? AND id = ?", GoalRepository::goal,
                siteId, goalId).stream().findFirst();
    }

    /**
     * Locks the site's goals for the rest of the transaction, so concurrent creations count them one after another.
     *
     * @param siteId the site
     */
    void lock(final UUID siteId) {
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", row -> { }, "goals:" + siteId);
    }

    /**
     * Counts the site's goals.
     *
     * @param siteId the site
     * @return the number of goals
     */
    int count(final UUID siteId) {
        return Objects.requireNonNull(jdbc.queryForObject("SELECT count(*) FROM goals WHERE site_id = ?",
                Integer.class, siteId));
    }

    /**
     * Saves a goal.
     *
     * @param siteId the site
     * @param definition the valid definition
     * @param createdBy the user who created it
     * @return the saved goal
     * @throws org.springframework.dao.DuplicateKeyException if the site has a goal with this name in any case
     */
    StoredGoal create(final UUID siteId, final Definition definition, final UUID createdBy) {
        return Objects.requireNonNull(jdbc.queryForObject("""
                INSERT INTO goals (site_id, name, type, path, event_name, count_by, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                RETURNING\s""" + COLUMNS, GoalRepository::goal, siteId, definition.name(),
                definition.type().apiName(), definition.path(), definition.eventName(),
                definition.countBy().apiName(), createdBy));
    }

    /**
     * Replaces a goal's definition.
     *
     * @param siteId the site
     * @param goalId the goal
     * @param definition the valid definition
     * @return the changed goal, or empty if the site has no such goal
     * @throws org.springframework.dao.DuplicateKeyException if another goal of the site has this name in any case
     */
    Optional<StoredGoal> update(final UUID siteId, final UUID goalId, final Definition definition) {
        return jdbc.query("""
                UPDATE goals SET name = ?, type = ?, path = ?, event_name = ?, count_by = ?, updated_at = now()
                WHERE site_id = ? AND id = ?
                RETURNING\s""" + COLUMNS, GoalRepository::goal, definition.name(), definition.type().apiName(),
                definition.path(), definition.eventName(), definition.countBy().apiName(), siteId, goalId)
                .stream().findFirst();
    }

    /**
     * Deletes a goal of the site.
     *
     * @param siteId the site
     * @param goalId the goal
     * @return whether it existed
     */
    boolean delete(final UUID siteId, final UUID goalId) {
        return jdbc.update("DELETE FROM goals WHERE site_id = ? AND id = ?", siteId, goalId) > 0;
    }

    private static StoredGoal goal(final ResultSet row, final int rowNumber) throws SQLException {
        return new StoredGoal(row.getObject("id", UUID.class),
                new Definition(row.getString("name"), Type.valueOf(row.getString("type").toUpperCase(Locale.ROOT)),
                        row.getString("path"), row.getString("event_name"),
                        CountBy.valueOf(row.getString("count_by").toUpperCase(Locale.ROOT))),
                row.getObject("created_by", UUID.class), row.getTimestamp("created_at").toInstant());
    }

    /** What completes a goal. */
    enum Type {

        /** A pageview of a page that matches the goal's path. */
        PAGEVIEW,

        /** A custom event of the goal's name. */
        EVENT,

        /** A custom event of the goal's name that carries revenue. */
        REVENUE;

        /** The API and database name: the lower-case constant name. */
        String apiName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** What a conversion is. */
    enum CountBy {

        /** A visit with an event that completes the goal. */
        VISITS,

        /** A visitor with an event that completes the goal, per day. */
        VISITORS;

        /** The API and database name: the lower-case constant name. */
        String apiName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * The definition of a goal, as checked by {@link Goals}.
     *
     * @param name the name, trimmed
     * @param type what completes the goal
     * @param path the page of a pageview goal, else {@code null}
     * @param eventName the custom event of an event or revenue goal, else {@code null}
     * @param countBy what a conversion is
     */
    record Definition(String name, Type type, @Nullable String path, @Nullable String eventName, CountBy countBy) {

        /** Checks that a pageview goal has only a path and the other types only an event name. */
        Definition {
            Objects.requireNonNull(name, "name must not be null");
            Objects.requireNonNull(type, "type must not be null");
            Objects.requireNonNull(countBy, "countBy must not be null");
            if ((type == Type.PAGEVIEW) != (path != null) || (type == Type.PAGEVIEW) == (eventName != null)) {
                throw new IllegalArgumentException("a pageview goal has a path, the other types an event name");
            }
        }

        /**
         * The condition an event must meet to complete the goal. A path's {@code *} becomes the {@code LIKE}
         * wildcard; its other characters, {@code %} and {@code _} included, are compared as they are.
         */
        Filters.Condition condition() {
            return switch (type) {
                case PAGEVIEW -> new Filters.Condition("name = 'pageview' AND pathname LIKE ?",
                        List.of(like(Objects.requireNonNull(path))));
                case EVENT -> new Filters.Condition("name = ?", List.of(Objects.requireNonNull(eventName)));
                case REVENUE -> new Filters.Condition("name = ? AND revenue_amount IS NOT NULL",
                        List.of(Objects.requireNonNull(eventName)));
            };
        }

        private static String like(final String path) {
            return path.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_").replace('*', '%');
        }
    }

    /**
     * A goal.
     *
     * @param id the goal
     * @param definition what completes it and what a conversion is
     * @param createdBy the user who created it, or {@code null} if their account was deleted
     * @param createdAt when it was created
     */
    record StoredGoal(UUID id, Definition definition, @Nullable UUID createdBy, Instant createdAt) {

        /** Checks that no required value is null. */
        StoredGoal {
            Objects.requireNonNull(id, "id must not be null");
            Objects.requireNonNull(definition, "definition must not be null");
            Objects.requireNonNull(createdAt, "createdAt must not be null");
        }
    }
}

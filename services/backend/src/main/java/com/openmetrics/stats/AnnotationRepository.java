package com.openmetrics.stats;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Annotations in PostgreSQL ({@code annotations}). Every read and write names the site, which the caller has
 * authorized, so an annotation of another site is never found.
 */
@Repository
@OnlyInRoles(Role.APP)
class AnnotationRepository {

    private static final String COLUMNS = "id, date, text, created_by, created_at";

    private final JdbcTemplate jdbc;

    AnnotationRepository(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /**
     * Returns the site's annotations, sorted by date, then by when they were added.
     *
     * @param siteId the site
     * @return the annotations
     */
    List<StoredAnnotation> list(final UUID siteId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM annotations WHERE site_id = ? ORDER BY date, created_at, id",
                AnnotationRepository::annotation, siteId);
    }

    /**
     * Returns an annotation of the site.
     *
     * @param siteId the site
     * @param annotationId the annotation
     * @return the annotation, or empty
     */
    Optional<StoredAnnotation> find(final UUID siteId, final UUID annotationId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM annotations WHERE site_id = ? AND id = ?",
                AnnotationRepository::annotation, siteId, annotationId).stream().findFirst();
    }

    /**
     * Locks the site's annotations for the rest of the transaction, so concurrent additions count them one after
     * another.
     *
     * @param siteId the site
     */
    void lock(final UUID siteId) {
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", row -> { }, "annotations:" + siteId);
    }

    /**
     * Counts the site's annotations.
     *
     * @param siteId the site
     * @return the number of annotations
     */
    int count(final UUID siteId) {
        return Objects.requireNonNull(jdbc.queryForObject("SELECT count(*) FROM annotations WHERE site_id = ?",
                Integer.class, siteId));
    }

    /**
     * Adds an annotation.
     *
     * @param siteId the site
     * @param date the day, in the site's timezone
     * @param text the text, trimmed
     * @param createdBy the user who added it
     * @return the added annotation
     */
    StoredAnnotation create(final UUID siteId, final LocalDate date, final String text, final UUID createdBy) {
        return Objects.requireNonNull(jdbc.queryForObject("""
                INSERT INTO annotations (site_id, date, text, created_by) VALUES (?, ?, ?, ?)
                RETURNING\s""" + COLUMNS, AnnotationRepository::annotation, siteId, date, text, createdBy));
    }

    /**
     * Changes an annotation of the site.
     *
     * @param siteId the site
     * @param annotationId the annotation
     * @param date the new day
     * @param text the new text, trimmed
     * @return the changed annotation, or empty if it does not exist
     */
    Optional<StoredAnnotation> update(final UUID siteId, final UUID annotationId, final LocalDate date,
            final String text) {
        return jdbc.query("UPDATE annotations SET date = ?, text = ? WHERE site_id = ? AND id = ? RETURNING " + COLUMNS,
                AnnotationRepository::annotation, date, text, siteId, annotationId).stream().findFirst();
    }

    /**
     * Deletes an annotation of the site.
     *
     * @param siteId the site
     * @param annotationId the annotation
     * @return whether it existed
     */
    boolean delete(final UUID siteId, final UUID annotationId) {
        return jdbc.update("DELETE FROM annotations WHERE site_id = ? AND id = ?", siteId, annotationId) > 0;
    }

    private static StoredAnnotation annotation(final ResultSet row, final int rowNumber) throws SQLException {
        return new StoredAnnotation(row.getObject("id", UUID.class), row.getObject("date", LocalDate.class),
                row.getString("text"), row.getObject("created_by", UUID.class),
                row.getTimestamp("created_at").toInstant());
    }

    /**
     * An annotation.
     *
     * @param id the annotation
     * @param date the day, in the site's timezone
     * @param text the text
     * @param createdBy the user who added it, or {@code null} if their account was deleted
     * @param createdAt when it was added
     */
    record StoredAnnotation(UUID id, LocalDate date, String text, @Nullable UUID createdBy, Instant createdAt) {

        /** Checks the values. */
        StoredAnnotation {
            Objects.requireNonNull(id, "id must not be null");
            Objects.requireNonNull(date, "date must not be null");
            Objects.requireNonNull(text, "text must not be null");
            Objects.requireNonNull(createdAt, "createdAt must not be null");
        }
    }
}

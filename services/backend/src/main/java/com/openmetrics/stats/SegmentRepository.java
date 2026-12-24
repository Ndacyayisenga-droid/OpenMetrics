package com.openmetrics.stats;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Saved segments in PostgreSQL ({@code saved_segments}). Every read and write names the site, which the caller has
 * authorized, so a segment of another site is never found.
 */
@Repository
@OnlyInRoles(Role.APP)
class SegmentRepository {

    private static final String COLUMNS = "id, name, filters, created_by, created_at";

    private final JdbcTemplate jdbc;

    SegmentRepository(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /**
     * Returns the site's segments, sorted by name regardless of case.
     *
     * @param siteId the site
     * @return the segments
     */
    List<StoredSegment> list(final UUID siteId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM saved_segments WHERE site_id = ? ORDER BY lower(name), id",
                SegmentRepository::segment, siteId);
    }

    /**
     * Returns a segment of the site.
     *
     * @param siteId the site
     * @param segmentId the segment
     * @return the segment, or empty
     */
    Optional<StoredSegment> find(final UUID siteId, final UUID segmentId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM saved_segments WHERE site_id = ? AND id = ?",
                SegmentRepository::segment, siteId, segmentId).stream().findFirst();
    }

    /**
     * Locks the site's segments for the rest of the transaction, so concurrent saves count them one after another.
     *
     * @param siteId the site
     */
    void lock(final UUID siteId) {
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", row -> { }, "saved_segments:" + siteId);
    }

    /**
     * Counts the site's segments.
     *
     * @param siteId the site
     * @return the number of segments
     */
    int count(final UUID siteId) {
        return Objects.requireNonNull(jdbc.queryForObject("SELECT count(*) FROM saved_segments WHERE site_id = ?",
                Integer.class, siteId));
    }

    /**
     * Saves a segment.
     *
     * @param siteId the site
     * @param name the name, trimmed
     * @param filters the valid filters
     * @param createdBy the user who saved it
     * @return the saved segment
     * @throws org.springframework.dao.DuplicateKeyException if the site has a segment with this name in any case
     */
    StoredSegment create(final UUID siteId, final String name, final List<String> filters, final UUID createdBy) {
        return Objects.requireNonNull(jdbc.queryForObject("""
                INSERT INTO saved_segments (site_id, name, filters, created_by) VALUES (?, ?, ?, ?)
                RETURNING\s""" + COLUMNS, SegmentRepository::segment, siteId, name, filters.toArray(String[]::new),
                createdBy));
    }

    /**
     * Deletes a segment of the site.
     *
     * @param siteId the site
     * @param segmentId the segment
     * @return whether it existed
     */
    boolean delete(final UUID siteId, final UUID segmentId) {
        return jdbc.update("DELETE FROM saved_segments WHERE site_id = ? AND id = ?", siteId, segmentId) > 0;
    }

    private static StoredSegment segment(final ResultSet row, final int rowNumber) throws SQLException {
        final Array filters = row.getArray("filters");
        return new StoredSegment(row.getObject("id", UUID.class), row.getString("name"),
                Arrays.asList((String[]) filters.getArray()), row.getObject("created_by", UUID.class),
                row.getTimestamp("created_at").toInstant());
    }

    /**
     * A saved segment.
     *
     * @param id the segment
     * @param name the name
     * @param filters the Stats API {@code filter} values
     * @param createdBy the user who saved it, or {@code null} if their account was deleted
     * @param createdAt when it was saved
     */
    record StoredSegment(UUID id, String name, List<String> filters, @Nullable UUID createdBy, Instant createdAt) {

        /** Checks the values and copies the filters. */
        StoredSegment {
            Objects.requireNonNull(id, "id must not be null");
            Objects.requireNonNull(name, "name must not be null");
            filters = List.copyOf(filters);
            Objects.requireNonNull(createdAt, "createdAt must not be null");
        }
    }
}

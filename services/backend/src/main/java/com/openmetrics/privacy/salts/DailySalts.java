package com.openmetrics.privacy.salts;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * The visitor-hashing salts (docs/ARCHITECTURE.md sections 6.1 and 9.3, ADR 008): one random 32-byte salt per site
 * and site-local date, created on first use and stored in {@code daily_salts}, so every instance and every restart
 * hashes a visitor the same way during a day. The privacy module deletes each salt once it is older than its site's
 * previous local date, after which nobody can recompute a {@code visitor_id} from an IP address and user agent.
 *
 * <p>Reads PostgreSQL on every call; ingest keeps the salts it uses in memory for a short time.
 */
@Service
public class DailySalts {

    /** The length of a salt in bytes. */
    public static final int LENGTH = 32;

    /**
     * How far a local date may be from today in UTC. Site-local dates are at most one day from the UTC date (UTC-12
     * to UTC+14), and the previous local date one more: older dates are refused, so a deleted salt is never created
     * again.
     */
    private static final int MAX_DAYS_BEFORE = 2;

    private static final int MAX_DAYS_AFTER = 1;

    private final JdbcTemplate jdbc;

    private final SecureRandom random;

    private final Clock clock;

    @Autowired
    DailySalts(final JdbcTemplate jdbc, final Clock clock) {
        this(jdbc, new SecureRandom(), clock);
    }

    DailySalts(final JdbcTemplate jdbc, final SecureRandom random, final Clock clock) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.random = Objects.requireNonNull(random, "random must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * The salt of a site for a local date, created if it does not exist yet. Instances that create it at the same
     * time all get the one that was stored first.
     *
     * @param siteId the site
     * @param localDate the date in the site's timezone; at most two days before and one day after today in UTC
     * @return a copy of the 32-byte salt
     * @throws IllegalArgumentException if the date is outside that range
     * @throws org.springframework.dao.DataAccessException if PostgreSQL cannot be read or written, or the site does
     *     not exist
     */
    public byte[] salt(final UUID siteId, final LocalDate localDate) {
        Objects.requireNonNull(siteId, "siteId must not be null");
        Objects.requireNonNull(localDate, "localDate must not be null");
        final LocalDate today = LocalDate.now(clock);
        if (localDate.isBefore(today.minusDays(MAX_DAYS_BEFORE))
                || localDate.isAfter(today.plusDays(MAX_DAYS_AFTER))) {
            throw new IllegalArgumentException("localDate must be within " + MAX_DAYS_BEFORE + " days before and "
                    + MAX_DAYS_AFTER + " day after today in UTC");
        }
        final List<byte[]> stored = read(siteId, localDate);
        if (!stored.isEmpty()) {
            return stored.getFirst();
        }
        final byte[] salt = new byte[LENGTH];
        random.nextBytes(salt);
        jdbc.update("""
                INSERT INTO daily_salts (site_id, local_date, salt) VALUES (?, ?, ?)
                ON CONFLICT (site_id, local_date) DO NOTHING
                """, siteId, localDate, salt);
        // A separate statement: in READ COMMITTED it sees the salt of an instance that inserted first.
        return jdbc.queryForObject("SELECT salt FROM daily_salts WHERE site_id = ? AND local_date = ?",
                byte[].class, siteId, localDate);
    }

    private List<byte[]> read(final UUID siteId, final LocalDate localDate) {
        return jdbc.queryForList("SELECT salt FROM daily_salts WHERE site_id = ? AND local_date = ?", byte[].class,
                siteId, localDate);
    }
}

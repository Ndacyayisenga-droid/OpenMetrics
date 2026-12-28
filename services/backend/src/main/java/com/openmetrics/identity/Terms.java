package com.openmetrics.identity;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * The terms of service and who accepted which version (issue #401). The published interface of the Identity module
 * for the other modules: {@code Authorization} refuses the organization's operations with
 * {@code 403 terms_not_accepted} to a user for whom {@link #accepted(UUID)} is false.
 */
@Service
public class Terms {

    private final TermsProperties properties;

    private final JdbcTemplate jdbc;

    Terms(final TermsProperties properties, final JdbcTemplate jdbc) {
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /**
     * Returns the version users must accept.
     *
     * @return the current version, or empty while the service requires none
     */
    public Optional<String> currentVersion() {
        return Optional.ofNullable(properties.version());
    }

    /**
     * Returns whether the user may use the service as far as the terms go: they accepted the current version, or the
     * service requires none.
     *
     * @param userId the user
     * @return whether nothing is left to accept
     */
    public boolean accepted(final UUID userId) {
        Objects.requireNonNull(userId, "userId must not be null");
        return currentVersion().isEmpty() || acceptedAt(userId).isPresent();
    }

    /**
     * Returns when the user accepted the current version.
     *
     * @param userId the user
     * @return the time, or empty if they have not, or the service requires no terms
     */
    public Optional<Instant> acceptedAt(final UUID userId) {
        Objects.requireNonNull(userId, "userId must not be null");
        final Optional<String> version = currentVersion();
        if (version.isEmpty()) {
            return Optional.empty();
        }
        final List<Timestamp> found = jdbc.queryForList(
                "SELECT accepted_at FROM terms_acceptances WHERE user_id = ? AND version = ?", Timestamp.class, userId,
                version.get());
        return found.stream().findFirst().map(Timestamp::toInstant);
    }

    /**
     * Records that the user accepted a version; accepting it again keeps the first time.
     *
     * @param userId the user
     * @param version the version the user was shown
     * @return when the user accepted it
     * @throws TermsOutdatedException if the version is not the current one, or the service requires no terms
     */
    public Instant accept(final UUID userId, final String version) {
        Objects.requireNonNull(userId, "userId must not be null");
        Objects.requireNonNull(version, "version must not be null");
        final String current = currentVersion().orElseThrow(
                () -> new TermsOutdatedException("Open Metrics has no terms to accept."));
        if (!current.equals(version.strip())) {
            throw new TermsOutdatedException(
                    "These terms are no longer the current version. Reload the page and read the current terms.");
        }
        jdbc.update("INSERT INTO terms_acceptances (user_id, version) VALUES (?, ?) ON CONFLICT DO NOTHING", userId,
                current);
        return acceptedAt(userId).orElseThrow();
    }
}

package com.openmetrics.keys;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Reads and writes the PostgreSQL table {@code api_keys}. Reads and writes for the Management API take the
 * organization ID from the authorization decision, so a key of another organization is never found.
 */
@Repository
class ApiKeyRepository {

    /**
     * A key as the Management API shows it.
     *
     * @param id the key
     * @param name what it is for
     * @param prefix the first characters of its secret
     * @param scopes what it may do
     * @param createdAt when it was created
     * @param lastUsedAt when it was last accepted, to the minute, or {@code null}
     * @param previousKeyExpiresAt when its previous secret stops working, or {@code null} if it no longer works
     */
    record StoredApiKey(UUID id, String name, String prefix, Set<ApiKeyScope> scopes, Instant createdAt,
            @Nullable Instant lastUsedAt, @Nullable Instant previousKeyExpiresAt) {
    }

    /**
     * A key whose current or previous secret matched a presented secret.
     *
     * @param id the key
     * @param organizationId its organization
     * @param scopes what it may do
     */
    record Match(UUID id, UUID organizationId, Set<ApiKeyScope> scopes) {
    }

    private static final String COLUMNS = """
            id, name, prefix, scopes, created_at, last_used_at,
            CASE WHEN previous_key_expires_at > now() THEN previous_key_expires_at END AS previous_expires_at
            """;

    private final JdbcTemplate jdbc;

    ApiKeyRepository(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /**
     * Locks the organization's row until the transaction ends, so concurrent creations count the keys one after
     * the other.
     *
     * @param organizationId the organization
     */
    void lockOrganization(final UUID organizationId) {
        jdbc.queryForList("SELECT id FROM organizations WHERE id = ? FOR UPDATE", UUID.class, organizationId);
    }

    /**
     * Returns the organization's keys that are not revoked, newest first.
     *
     * @param organizationId the organization
     * @return the keys
     */
    List<StoredApiKey> list(final UUID organizationId) {
        return jdbc.query("SELECT " + COLUMNS + """
                FROM api_keys WHERE organization_id = ? AND revoked_at IS NULL ORDER BY created_at DESC, id DESC
                """, (row, number) -> stored(row), organizationId);
    }

    /**
     * Stores a new key.
     *
     * @param organizationId its organization
     * @param name what it is for
     * @param scopes what it may do
     * @param prefix the first characters of its secret
     * @param hash the SHA-256 hash of its secret
     * @return the key
     */
    StoredApiKey insert(final UUID organizationId, final String name, final Set<ApiKeyScope> scopes,
            final String prefix, final byte[] hash) {
        return Objects.requireNonNull(jdbc.queryForObject("""
                INSERT INTO api_keys (organization_id, name, scopes, prefix, key_hash) VALUES (?, ?, ?, ?, ?)
                RETURNING""" + " " + COLUMNS, (row, number) -> stored(row),
                organizationId, name, values(scopes), prefix, hash));
    }

    /**
     * Replaces a key's secret. The current secret becomes the previous one for the grace period; a previous secret
     * still in an earlier grace period stops working at once, so only one previous secret exists.
     *
     * @param organizationId the organization
     * @param keyId the key
     * @param prefix the first characters of the new secret
     * @param hash the SHA-256 hash of the new secret
     * @param graceHours hours the current secret keeps working; 0 refuses it at once
     * @return the key, or empty if the organization has no such key that is not revoked
     */
    Optional<StoredApiKey> rotate(final UUID organizationId, final UUID keyId, final String prefix,
            final byte[] hash, final int graceHours) {
        return jdbc.query("""
                UPDATE api_keys SET
                    previous_key_hash = CASE WHEN ? > 0 THEN key_hash END,
                    previous_key_expires_at = CASE WHEN ? > 0 THEN now() + make_interval(hours => ?) END,
                    key_hash = ?, prefix = ?
                WHERE id = ? AND organization_id = ? AND revoked_at IS NULL
                RETURNING""" + " " + COLUMNS, (row, number) -> stored(row),
                graceHours, graceHours, graceHours, hash, prefix, keyId, organizationId).stream().findFirst();
    }

    /**
     * Revokes a key: its current and previous secrets stop working at once.
     *
     * @param organizationId the organization
     * @param keyId the key
     * @return the prefix of its secret, or empty if the organization has no such key that is not revoked
     */
    Optional<String> revoke(final UUID organizationId, final UUID keyId) {
        return jdbc.queryForList("""
                UPDATE api_keys SET revoked_at = now(), previous_key_hash = NULL, previous_key_expires_at = NULL
                WHERE id = ? AND organization_id = ? AND revoked_at IS NULL
                RETURNING prefix
                """, String.class, keyId, organizationId).stream().findFirst();
    }

    /**
     * Finds the key that is not revoked whose current secret, or previous secret in its grace period, has the hash.
     *
     * @param hash the SHA-256 hash of a presented secret
     * @return the key, or empty
     */
    Optional<Match> findByHash(final byte[] hash) {
        return jdbc.query("""
                SELECT id, organization_id, scopes FROM api_keys
                WHERE revoked_at IS NULL
                  AND (key_hash = ? OR (previous_key_hash = ? AND previous_key_expires_at > now()))
                """, (row, number) -> new Match(row.getObject("id", UUID.class),
                        row.getObject("organization_id", UUID.class), scopes(row.getArray("scopes"))),
                hash, hash).stream().findFirst();
    }

    /**
     * Records that a key was used, at most once a minute, so frequent requests do not write every time.
     *
     * @param keyId the key
     */
    void touch(final UUID keyId) {
        jdbc.update("""
                UPDATE api_keys SET last_used_at = date_trunc('minute', now())
                WHERE id = ? AND (last_used_at IS NULL OR last_used_at < date_trunc('minute', now()))
                """, keyId);
    }

    private static StoredApiKey stored(final ResultSet row) throws SQLException {
        return new StoredApiKey(row.getObject("id", UUID.class), row.getString("name"), row.getString("prefix"),
                scopes(row.getArray("scopes")), instant(row.getTimestamp("created_at")),
                nullableInstant(row.getTimestamp("last_used_at")),
                nullableInstant(row.getTimestamp("previous_expires_at")));
    }

    private static String[] values(final Set<ApiKeyScope> scopes) {
        return scopes.stream().map(ApiKeyScope::value).sorted().toArray(String[]::new);
    }

    private static Set<ApiKeyScope> scopes(final Array array) throws SQLException {
        final Set<ApiKeyScope> scopes = EnumSet.noneOf(ApiKeyScope.class);
        for (final Object value : (Object[]) array.getArray()) {
            scopes.add(ApiKeyScope.of((String) value)
                    .orElseThrow(() -> new IllegalStateException("Unknown stored scope: " + value)));
        }
        return Set.copyOf(scopes);
    }

    private static Instant instant(final @Nullable Timestamp timestamp) {
        return Objects.requireNonNull(timestamp, "timestamp must not be null").toInstant();
    }

    private static @Nullable Instant nullableInstant(final @Nullable Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}

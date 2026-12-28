package com.openmetrics.mail;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The addresses that get no more email (table {@code email_suppressions}, V51): the email provider reported a hard
 * bounce, an invalid address, a block or a spam complaint for them. Only a SHA-256 hash of the normalized address is
 * stored, so the table answers whether an address is suppressed and nothing else.
 */
@Component
class EmailSuppressions {

    /** The provider events that suppress an address. Soft bounces are retried by the provider and do not. */
    static final Set<String> SUPPRESSING_EVENTS = Set.of("hard_bounce", "invalid_email", "blocked", "spam");

    private final JdbcTemplate jdbc;

    EmailSuppressions(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /**
     * Records the event for the address, if it is one that suppresses it. The first reason is kept.
     *
     * @param address the recipient
     * @param event the provider's event, for example {@code hard_bounce}
     * @return the reason the address is now suppressed for, or empty when the event does not suppress
     */
    Optional<String> record(final String address, final String event) {
        final String reason = event.strip().toLowerCase(Locale.ROOT);
        if (!SUPPRESSING_EVENTS.contains(reason)) {
            return Optional.empty();
        }
        jdbc.update("INSERT INTO email_suppressions (address_hash, reason) VALUES (?, ?) ON CONFLICT DO NOTHING",
                hash(address), reason);
        return Optional.of(reason);
    }

    /**
     * Whether email to the address is suppressed.
     *
     * @param address the recipient
     * @return {@code true} when it must not be sent to
     */
    boolean isSuppressed(final String address) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM email_suppressions WHERE address_hash = ?)", Boolean.class, hash(address)));
    }

    /**
     * The stored form of an address: SHA-256 of the address in lower case without surrounding spaces, as lower-case
     * hex. The same as {@code encode(sha256(convert_to(lower(trim(address)), 'UTF8')), 'hex')} in PostgreSQL.
     *
     * @param address the address
     * @return 64 hex digits
     */
    static String hash(final String address) {
        try {
            final byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(address.strip().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}

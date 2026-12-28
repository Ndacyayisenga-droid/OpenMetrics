package com.openmetrics.notifications;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import com.openmetrics.mail.Language;

/** Reads and writes {@code notifications} and {@code notification_settings}. */
@Repository
class NotificationRepository {

    /**
     * A notification in the notification centre.
     *
     * @param id the id
     * @param kind the kind's key
     * @param organizationId the organization, or null
     * @param title the title
     * @param body the text
     * @param link the path of the cause, or null
     * @param createdAt when it was sent
     * @param readAt when the user read it, or null
     */
    record Stored(UUID id, String kind, @Nullable UUID organizationId, String title, String body,
            @Nullable String link, OffsetDateTime createdAt, @Nullable OffsetDateTime readAt) {
    }

    /**
     * A user's channels for a kind.
     *
     * @param email by email
     * @param inApp in the notification centre
     */
    record Channels(boolean email, boolean inApp) {

        /** The channels of a kind the user did not set. */
        static final Channels DEFAULT = new Channels(true, true);
    }

    /**
     * A recipient.
     *
     * @param userId the user
     * @param email the user's address, or null if the user has none
     * @param language the user's language
     */
    record Recipient(UUID userId, @Nullable String email, Language language) {
    }

    private static final RowMapper<Recipient> RECIPIENT = (row, number) -> new Recipient(row.getObject(1, UUID.class),
            row.getString(2), Language.of(row.getString(3)));

    private final JdbcTemplate jdbc;

    NotificationRepository(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /** The users of an organization with one of the roles (all members if roles is empty), with their addresses. */
    List<Recipient> members(final UUID organizationId, final Collection<String> roles) {
        final String sql = """
                SELECT u.id, u.email, u.locale FROM memberships m JOIN users u ON u.id = m.user_id
                WHERE m.organization_id = ? %s ORDER BY u.id
                """.formatted(roles.isEmpty() ? "" : "AND m.role = ANY (?)");
        return roles.isEmpty()
                ? jdbc.query(sql, RECIPIENT, organizationId)
                : jdbc.query(sql, RECIPIENT, organizationId, roles.toArray(String[]::new));
    }

    /** The users with their addresses; users that do not exist are left out. */
    List<Recipient> users(final Collection<UUID> userIds) {
        if (userIds.isEmpty()) {
            return List.of();
        }
        return jdbc.query("SELECT id, email, locale FROM users WHERE id = ANY (?) ORDER BY id", RECIPIENT,
                (Object) userIds.toArray(UUID[]::new));
    }

    /** The user with an address, compared without regard to case: one or none. */
    List<Recipient> userWithEmail(final String email) {
        return jdbc.query("SELECT id, email, locale FROM users WHERE lower(email) = lower(?) ORDER BY id LIMIT 1",
                RECIPIENT, email);
    }

    /** The channels the user set, by kind key. */
    Map<String, Channels> settings(final UUID userId) {
        final Map<String, Channels> settings = new HashMap<>();
        jdbc.query("SELECT kind, email, in_app FROM notification_settings WHERE user_id = ?",
                row -> {
                    settings.put(row.getString(1), new Channels(row.getBoolean(2), row.getBoolean(3)));
                }, userId);
        return settings;
    }

    void saveSetting(final UUID userId, final String kind, final Channels channels) {
        jdbc.update("""
                INSERT INTO notification_settings (user_id, kind, email, in_app) VALUES (?, ?, ?, ?)
                ON CONFLICT (user_id, kind) DO UPDATE SET email = excluded.email, in_app = excluded.in_app
                """, userId, kind, channels.email(), channels.inApp());
    }

    /**
     * Stores a notification for a user, in the user's language, unless the user has one with its key.
     *
     * @return whether it was stored
     */
    boolean insert(final UUID userId, final Notice notice, final Notice.Content content, final boolean inApp) {
        return jdbc.update("""
                INSERT INTO notifications (user_id, organization_id, kind, title, body, link, dedupe_key, in_app)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (user_id, dedupe_key) DO NOTHING
                """, userId, notice.organizationId(), notice.kind().key(), cut(content.title(), 200),
                cut(content.body(), 2000), notice.link(), notice.dedupeKey(), inApp) == 1;
    }

    /** The newest notifications of the notification centre. */
    List<Stored> list(final UUID userId, final int limit) {
        return jdbc.query("""
                SELECT id, kind, organization_id, title, body, link, created_at, read_at FROM notifications
                WHERE user_id = ? AND in_app ORDER BY created_at DESC, id DESC LIMIT ?
                """, (row, number) -> new Stored(row.getObject(1, UUID.class), row.getString(2),
                row.getObject(3, UUID.class), row.getString(4), row.getString(5), row.getString(6),
                offset(Objects.requireNonNull(row.getTimestamp(7))), optionalOffset(row.getTimestamp(8))),
                userId, limit);
    }

    int unread(final UUID userId) {
        return Optional.ofNullable(jdbc.queryForObject(
                "SELECT count(*) FROM notifications WHERE user_id = ? AND in_app AND read_at IS NULL", Integer.class,
                userId)).orElse(0);
    }

    /** Marks the user's notifications read: the ones listed, or all if ids is null. */
    int markRead(final UUID userId, final @Nullable Collection<UUID> ids, final Instant at) {
        if (ids == null) {
            return jdbc.update("UPDATE notifications SET read_at = ? WHERE user_id = ? AND read_at IS NULL",
                    Timestamp.from(at), userId);
        }
        return jdbc.update("""
                UPDATE notifications SET read_at = ? WHERE user_id = ? AND read_at IS NULL AND id = ANY (?)
                """, Timestamp.from(at), userId, ids.toArray(UUID[]::new));
    }

    int deleteBefore(final Instant before) {
        return jdbc.update("DELETE FROM notifications WHERE created_at < ?", Timestamp.from(before));
    }

    private static String cut(final String text, final int length) {
        return text.length() <= length ? text : text.substring(0, length - 1) + "…";
    }

    private static OffsetDateTime offset(final Timestamp timestamp) {
        return timestamp.toInstant().atOffset(ZoneOffset.UTC);
    }

    private static @Nullable OffsetDateTime optionalOffset(final @Nullable Timestamp timestamp) {
        return timestamp == null ? null : offset(timestamp);
    }
}

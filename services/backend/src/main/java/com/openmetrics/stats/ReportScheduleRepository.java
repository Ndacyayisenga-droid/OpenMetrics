package com.openmetrics.stats;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.mail.Language;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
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
 * Scheduled email reports in PostgreSQL ({@code report_schedules} and {@code report_schedule_recipients}, V39). The
 * reads and writes of the Management API name the site, which the caller has authorized, so a schedule of another
 * site is never found; the worker reads due schedules of every site, and the links of the emails find a recipient
 * by its token alone.
 */
@Repository
@OnlyInRoles({Role.APP, Role.WORKER})
class ReportScheduleRepository {

    private static final String COLUMNS = "s.id, s.site_id, s.standard_report, s.report_id, r.name AS report_name,"
            + " s.frequency, s.next_run_at, s.last_period_end, s.last_sent_at, s.created_by, s.created_at,"
            + " s.updated_at";

    private static final String FROM = " FROM report_schedules s LEFT JOIN report_definitions r ON r.id = s.report_id";

    private final JdbcTemplate jdbc;

    ReportScheduleRepository(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /**
     * Returns the site's schedules with their recipients, oldest first.
     *
     * @param siteId the site
     * @param organizationId the site's organization, which tells whether a member recipient is still a member
     * @return the schedules
     */
    List<StoredSchedule> list(final UUID siteId, final UUID organizationId) {
        final List<StoredSchedule> schedules = jdbc.query("SELECT " + COLUMNS + FROM
                + " WHERE s.site_id = ? ORDER BY s.created_at, s.id", ReportScheduleRepository::schedule, siteId);
        final Map<UUID, List<StoredRecipient>> recipients = recipients(
                schedules.stream().map(StoredSchedule::id).toList(), organizationId);
        return schedules.stream()
                .map(schedule -> schedule.withRecipients(recipients.getOrDefault(schedule.id(), List.of())))
                .toList();
    }

    /**
     * Returns a schedule of the site with its recipients.
     *
     * @param siteId the site
     * @param scheduleId the schedule
     * @param organizationId the site's organization
     * @return the schedule, or empty
     */
    Optional<StoredSchedule> find(final UUID siteId, final UUID scheduleId, final UUID organizationId) {
        return jdbc.query("SELECT " + COLUMNS + FROM + " WHERE s.site_id = ? AND s.id = ?",
                ReportScheduleRepository::schedule, siteId, scheduleId).stream().findFirst()
                .map(schedule -> schedule.withRecipients(
                        recipients(List.of(scheduleId), organizationId).getOrDefault(scheduleId, List.of())));
    }

    /**
     * Locks the site's schedules for the rest of the transaction, so concurrent writes count them one after another.
     *
     * @param siteId the site
     */
    void lock(final UUID siteId) {
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", row -> { }, "report_schedules:" + siteId);
    }

    /**
     * Counts the site's schedules.
     *
     * @param siteId the site
     * @return the number of schedules
     */
    int count(final UUID siteId) {
        return Objects.requireNonNull(jdbc.queryForObject("SELECT count(*) FROM report_schedules WHERE site_id = ?",
                Integer.class, siteId));
    }

    /**
     * Saves a schedule without recipients.
     *
     * @return the schedule's ID
     */
    UUID create(final UUID siteId, final ScheduledReport report, final String frequency, final Instant nextRunAt,
            final UUID createdBy) {
        return Objects.requireNonNull(jdbc.queryForObject("""
                INSERT INTO report_schedules (site_id, standard_report, report_id, frequency, next_run_at, created_by)
                VALUES (?, ?, ?, ?, ?, ?) RETURNING id
                """, UUID.class, siteId, report.standard(), report.reportId(), frequency,
                Timestamp.from(nextRunAt), createdBy));
    }

    /**
     * Changes a schedule's report and frequency, and its next run when the frequency changed.
     *
     * @return whether the site has the schedule
     */
    boolean update(final UUID siteId, final UUID scheduleId, final ScheduledReport report, final String frequency,
            final Instant nextRunAt) {
        return jdbc.update("""
                UPDATE report_schedules
                SET standard_report = ?, report_id = ?,
                    next_run_at = CASE WHEN frequency = ? THEN next_run_at ELSE ? END, frequency = ?
                WHERE site_id = ? AND id = ?
                """, report.standard(), report.reportId(), frequency, Timestamp.from(nextRunAt), frequency, siteId,
                scheduleId) == 1;
    }

    /**
     * Deletes a schedule and its recipients.
     *
     * @return whether the site had the schedule
     */
    boolean delete(final UUID siteId, final UUID scheduleId) {
        return jdbc.update("DELETE FROM report_schedules WHERE site_id = ? AND id = ?", siteId, scheduleId) == 1;
    }

    /**
     * Returns the members of an organization with one of the addresses, regardless of case, leaving out blocked
     * accounts.
     *
     * @param organizationId the organization
     * @param emails the addresses
     * @return each found address, in lower case, with its user
     */
    Map<String, UUID> members(final UUID organizationId, final Collection<String> emails) {
        final Map<String, UUID> members = new HashMap<>();
        if (emails.isEmpty()) {
            return members;
        }
        jdbc.query("""
                SELECT lower(u.email) AS email, u.id FROM users u
                JOIN memberships m ON m.user_id = u.id AND m.organization_id = ?
                WHERE u.disabled_at IS NULL AND lower(u.email) = ANY (?)
                """, row -> {
                    members.putIfAbsent(row.getString("email"), row.getObject("id", UUID.class));
                }, organizationId, emails.stream().map(email -> email.toLowerCase(Locale.ROOT)).toArray(String[]::new));
        return members;
    }

    /**
     * Adds a recipient.
     *
     * @param scheduleId the schedule
     * @param email the address
     * @param userId the member with this address, or {@code null} for an address that must be confirmed
     * @param confirmTokenHash the hash of the confirmation link's token, or {@code null} for a member
     * @param confirmSentAt when the confirmation email was queued, or {@code null} for a member
     * @param unsubscribeToken the token of the unsubscribe links
     */
    void addRecipient(final UUID scheduleId, final String email, final @Nullable UUID userId,
            final byte @Nullable [] confirmTokenHash, final @Nullable Instant confirmSentAt,
            final String unsubscribeToken) {
        jdbc.update("""
                INSERT INTO report_schedule_recipients
                    (schedule_id, email, user_id, confirm_token_hash, confirm_sent_at, unsubscribe_token)
                VALUES (?, ?, ?, ?, ?, ?)
                """, scheduleId, email, userId, confirmTokenHash,
                confirmSentAt == null ? null : Timestamp.from(confirmSentAt), unsubscribeToken);
    }

    /**
     * Removes the recipients whose address is not among the ones to keep, regardless of case.
     *
     * @param scheduleId the schedule
     * @param keep the addresses that stay
     * @return the number of removed recipients
     */
    int removeOtherRecipients(final UUID scheduleId, final Collection<String> keep) {
        return jdbc.update(
                "DELETE FROM report_schedule_recipients WHERE schedule_id = ? AND NOT (lower(email) = ANY (?))",
                scheduleId, keep.stream().map(email -> email.toLowerCase(Locale.ROOT)).toArray(String[]::new));
    }

    /**
     * Confirms the address of a confirmation link whose token is still valid. Confirming again keeps the first time.
     *
     * @param tokenHash the hash of the link's token
     * @param now the current time
     * @param sentAfter the oldest confirmation email whose link still works
     * @return the subscription, or empty for an unknown or expired token
     */
    Optional<Subscription> confirm(final byte[] tokenHash, final Instant now, final Instant sentAfter) {
        final List<UUID> confirmed = jdbc.queryForList("""
                UPDATE report_schedule_recipients SET confirmed_at = coalesce(confirmed_at, ?)
                WHERE confirm_token_hash = ? AND confirm_sent_at > ?
                RETURNING id
                """, UUID.class, Timestamp.from(now), tokenHash, Timestamp.from(sentAfter));
        return confirmed.stream().findFirst().flatMap(this::subscription);
    }

    /**
     * Stops the emails to the address of an unsubscribe link. Unsubscribing again keeps the first time.
     *
     * @param token the link's token
     * @param now the current time
     * @return the subscription, or empty for an unknown token
     */
    Optional<Subscription> unsubscribe(final String token, final Instant now) {
        final List<UUID> unsubscribed = jdbc.queryForList("""
                UPDATE report_schedule_recipients SET unsubscribed_at = coalesce(unsubscribed_at, ?)
                WHERE unsubscribe_token = ?
                RETURNING id
                """, UUID.class, Timestamp.from(now), token);
        return unsubscribed.stream().findFirst().flatMap(this::subscription);
    }

    private Optional<Subscription> subscription(final UUID recipientId) {
        return jdbc.query("""
                SELECT p.email, p.unsubscribed_at IS NOT NULL AS unsubscribed, st.name AS site_name,
                       s.standard_report, r.name AS report_name, s.frequency
                FROM report_schedule_recipients p
                JOIN report_schedules s ON s.id = p.schedule_id
                JOIN sites st ON st.id = s.site_id
                LEFT JOIN report_definitions r ON r.id = s.report_id
                WHERE p.id = ?
                """, (row, number) -> new Subscription(row.getString("email"), row.getString("site_name"),
                        reportName(row.getString("standard_report"), row.getString("report_name")),
                        row.getString("frequency"), row.getBoolean("unsubscribed")), recipientId)
                .stream().findFirst();
    }

    /**
     * Locks due schedules of active sites for the rest of the transaction, skipping those another worker holds.
     *
     * @param now the current time
     * @param limit the most schedules
     * @return the due schedules, without their recipients
     */
    List<Due> lockDue(final Instant now, final int limit) {
        return jdbc.query("SELECT " + COLUMNS + """
                , st.organization_id, st.name AS site_name, st.timezone, st.reporting_currency,
                  st.retention_months, st.location_precision
                FROM report_schedules s
                JOIN sites st ON st.id = s.site_id AND st.status = 'active'
                LEFT JOIN report_definitions r ON r.id = s.report_id
                WHERE s.next_run_at <= ?
                ORDER BY s.next_run_at
                LIMIT ?
                FOR UPDATE OF s SKIP LOCKED
                """, (row, number) -> new Due(schedule(row, number), row.getObject("organization_id", UUID.class),
                        row.getString("site_name"), row.getString("timezone"), row.getString("reporting_currency"),
                        row.getInt("retention_months"), row.getString("location_precision")),
                Timestamp.from(now), limit);
    }

    /**
     * Returns the recipients that get a schedule's emails: not unsubscribed, and confirmed or still a member.
     *
     * @param scheduleId the schedule
     * @param organizationId the site's organization
     * @return each recipient's address and unsubscribe token
     */
    List<Delivery> deliveries(final UUID scheduleId, final UUID organizationId) {
        return jdbc.query("""
                SELECT p.email, p.unsubscribe_token,
                       coalesce((SELECT u.locale FROM users u WHERE u.id = p.user_id),
                                (SELECT c.locale FROM report_schedules r JOIN users c ON c.id = r.created_by
                                 WHERE r.id = p.schedule_id)) AS locale
                FROM report_schedule_recipients p
                WHERE p.schedule_id = ? AND p.unsubscribed_at IS NULL
                  AND (p.confirmed_at IS NOT NULL
                       OR EXISTS (SELECT 1 FROM memberships m JOIN users u ON u.id = m.user_id
                                  WHERE m.user_id = p.user_id AND m.organization_id = ? AND u.disabled_at IS NULL))
                ORDER BY p.created_at, p.id
                """, (row, number) -> new Delivery(row.getString("email"), row.getString("unsubscribe_token"),
                Language.of(row.getString("locale"))),
                scheduleId, organizationId);
    }

    /**
     * Records a run: the period it sent, and the next run.
     *
     * @param scheduleId the schedule
     * @param periodEnd the last day of the period
     * @param sentAt when it sent emails, or {@code null} if it had no one to send to
     * @param nextRunAt the next run
     */
    void advance(final UUID scheduleId, final LocalDate periodEnd, final @Nullable Instant sentAt,
            final Instant nextRunAt) {
        jdbc.update("""
                UPDATE report_schedules
                SET last_period_end = ?, last_sent_at = coalesce(?, last_sent_at), next_run_at = ?
                WHERE id = ?
                """, periodEnd, sentAt == null ? null : Timestamp.from(sentAt), Timestamp.from(nextRunAt),
                scheduleId);
    }

    /**
     * Moves a schedule to its next run without sending, for a period that was already sent.
     *
     * @param scheduleId the schedule
     * @param nextRunAt the next run
     */
    void skip(final UUID scheduleId, final Instant nextRunAt) {
        jdbc.update("UPDATE report_schedules SET next_run_at = ? WHERE id = ?", Timestamp.from(nextRunAt),
                scheduleId);
    }

    /**
     * Returns a user's language, for an email sent at their request to someone without an account.
     *
     * @param userId the user
     * @return the language; English if the user is unknown
     */
    Language language(final UUID userId) {
        return Language.of(jdbc.queryForList("SELECT locale FROM users WHERE id = ?", String.class, userId).stream()
                .findFirst().orElse(null));
    }

    /**
     * Returns a site's name.
     *
     * @param siteId the site
     * @return its name
     */
    String siteName(final UUID siteId) {
        return Objects.requireNonNull(jdbc.queryForObject("SELECT name FROM sites WHERE id = ?", String.class,
                siteId));
    }

    /**
     * Returns whether a site has an environment.
     *
     * @param siteId the site
     * @param environment the environment's name
     * @return {@code true} if it has
     */
    boolean hasEnvironment(final UUID siteId, final String environment) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM environments WHERE site_id = ? AND name = ?)", Boolean.class, siteId,
                environment));
    }

    private Map<UUID, List<StoredRecipient>> recipients(final List<UUID> scheduleIds, final UUID organizationId) {
        final Map<UUID, List<StoredRecipient>> recipients = new HashMap<>();
        if (scheduleIds.isEmpty()) {
            return recipients;
        }
        jdbc.query("""
                SELECT p.schedule_id, p.email, p.confirmed_at IS NOT NULL AS confirmed,
                       p.unsubscribed_at IS NOT NULL AS unsubscribed,
                       EXISTS (SELECT 1 FROM memberships m JOIN users u ON u.id = m.user_id
                               WHERE m.user_id = p.user_id AND m.organization_id = ? AND u.disabled_at IS NULL)
                           AS member
                FROM report_schedule_recipients p
                WHERE p.schedule_id = ANY (?)
                ORDER BY p.created_at, p.id
                """, row -> {
                    final RecipientStatus status = row.getBoolean("unsubscribed") ? RecipientStatus.UNSUBSCRIBED
                            : row.getBoolean("confirmed") || row.getBoolean("member") ? RecipientStatus.ACTIVE
                            : RecipientStatus.PENDING;
                    recipients.computeIfAbsent(row.getObject("schedule_id", UUID.class), id -> new ArrayList<>())
                            .add(new StoredRecipient(row.getString("email"), status));
                }, organizationId, scheduleIds.toArray(UUID[]::new));
        return recipients;
    }

    private static StoredSchedule schedule(final ResultSet row, final int number) throws SQLException {
        final String standard = row.getString("standard_report");
        return new StoredSchedule(row.getObject("id", UUID.class), row.getObject("site_id", UUID.class),
                new ScheduledReport(standard, row.getObject("report_id", UUID.class)),
                reportName(standard, row.getString("report_name")), row.getString("frequency"),
                row.getTimestamp("next_run_at").toInstant(), row.getObject("last_period_end", LocalDate.class),
                instant(row.getTimestamp("last_sent_at")), row.getObject("created_by", UUID.class),
                row.getTimestamp("created_at").toInstant(), row.getTimestamp("updated_at").toInstant(), List.of());
    }

    private static String reportName(final @Nullable String standard, final @Nullable String custom) {
        return standard != null ? BuiltInReport.parse(standard).title() : Objects.requireNonNull(custom);
    }

    private static @Nullable Instant instant(final @Nullable Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    /**
     * What a schedule sends: exactly one of a standard report and a custom report.
     *
     * @param standard the standard report's API name, or {@code null}
     * @param reportId the custom report, or {@code null}
     */
    record ScheduledReport(@Nullable String standard, @Nullable UUID reportId) {

        /** Checks that exactly one is set. */
        ScheduledReport {
            if ((standard == null) == (reportId == null)) {
                throw new IllegalArgumentException("Exactly one of standard and reportId must be set");
            }
        }
    }

    /** Whether a recipient gets the emails. */
    enum RecipientStatus {
        ACTIVE, PENDING, UNSUBSCRIBED
    }

    /**
     * A recipient as the Management API shows it.
     *
     * @param email the address
     * @param status whether it gets the emails
     */
    record StoredRecipient(String email, RecipientStatus status) {
    }

    /**
     * A stored schedule.
     *
     * @param id the schedule
     * @param siteId its site
     * @param report what it sends
     * @param reportName the custom report's name, or the standard report's title
     * @param frequency {@code daily}, {@code weekly} or {@code monthly}
     * @param nextRunAt the next run
     * @param lastPeriodEnd the last day of the last period sent, or {@code null}
     * @param lastSentAt when it last sent, or {@code null}
     * @param createdBy who created it, or {@code null} once the account is deleted
     * @param createdAt when it was created
     * @param updatedAt when it was last changed
     * @param recipients its recipients, oldest first; empty where not read
     */
    record StoredSchedule(UUID id, UUID siteId, ScheduledReport report, String reportName, String frequency,
            Instant nextRunAt, @Nullable LocalDate lastPeriodEnd, @Nullable Instant lastSentAt,
            @Nullable UUID createdBy, Instant createdAt, Instant updatedAt, List<StoredRecipient> recipients) {

        /** Copies the recipients. */
        StoredSchedule {
            recipients = List.copyOf(recipients);
        }

        StoredSchedule withRecipients(final List<StoredRecipient> list) {
            return new StoredSchedule(id, siteId, report, reportName, frequency, nextRunAt, lastPeriodEnd, lastSentAt,
                    createdBy, createdAt, updatedAt, list);
        }
    }

    /**
     * A due schedule with what its run needs to know about the site.
     *
     * @param schedule the schedule
     * @param organizationId the site's organization
     * @param siteName the site's name
     * @param timezone the site's timezone
     * @param reportingCurrency the site's reporting currency
     * @param retentionMonths the site's retention period
     * @param locationPrecision the site's location precision, as the API names it
     */
    record Due(StoredSchedule schedule, UUID organizationId, String siteName, String timezone,
            String reportingCurrency, int retentionMonths, String locationPrecision) {
    }

    /**
     * Where one email of a run goes.
     *
     * @param email the address
     * @param unsubscribeToken the token of its unsubscribe link
     * @param language the recipient's language, or for an address without an account the schedule creator's
     */
    record Delivery(String email, String unsubscribeToken, Language language) {
    }

    /**
     * What an address gets, after it confirmed or unsubscribed.
     *
     * @param email the address
     * @param siteName the site's name
     * @param reportName the report's name
     * @param frequency the schedule's frequency
     * @param unsubscribed whether the address unsubscribed
     */
    record Subscription(String email, String siteName, String reportName, String frequency, boolean unsubscribed) {
    }
}

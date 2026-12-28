package com.openmetrics.stats;

import com.openmetrics.FieldError;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.SchedulePeriods;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.api.model.ReportScheduleInput;
import com.openmetrics.audit.Actor;
import com.openmetrics.audit.AuditLog;
import com.openmetrics.audit.Target;
import com.openmetrics.mail.EmailTemplate;
import com.openmetrics.mail.Language;
import com.openmetrics.mail.Mailer;
import com.openmetrics.sites.SiteAccess;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import com.openmetrics.stats.ReportScheduleRepository.ScheduledReport;
import com.openmetrics.stats.ReportScheduleRepository.StoredSchedule;
import com.openmetrics.stats.ReportScheduleRepository.Subscription;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Scheduled email reports (feature A18; contracts/openapi.yaml, Reports and Report emails tags). Owners, admins and
 * editors schedule a standard or custom report for up to 10 addresses. Members of the organization get the emails while they
 * are members; anyone else is sent a confirmation email first and gets nothing until confirming. Every report email
 * can be unsubscribed. {@link ReportScheduling} sends the emails.
 */
@Service
@OnlyInRoles(Role.APP)
class ReportSchedules {

    /** A site has at most this many schedules (contracts/openapi.yaml, {@code ReportScheduleList.data}). */
    static final int MAX_SCHEDULES = 20;

    private static final String NOT_FOUND = "No report schedule with this ID.";

    private static final String LINK_NOT_FOUND = "The link is unknown or has expired.";

    private static final String RECIPIENTS = "/recipients";

    private static final SecureRandom RANDOM = new SecureRandom();

    private final SiteAccess siteAccess;

    private final ReportScheduleRepository schedules;

    private final ReportRepository reports;

    private final Mailer mailer;

    private final AuditLog auditLog;

    private final ReportScheduleProperties properties;

    private final Clock clock;

    @Autowired
    ReportSchedules(final SiteAccess siteAccess, final ReportScheduleRepository schedules,
            final ReportRepository reports, final Mailer mailer, final AuditLog auditLog,
            final ReportScheduleProperties properties) {
        this(siteAccess, schedules, reports, mailer, auditLog, properties, Clock.systemUTC());
    }

    ReportSchedules(final SiteAccess siteAccess, final ReportScheduleRepository schedules,
            final ReportRepository reports, final Mailer mailer, final AuditLog auditLog,
            final ReportScheduleProperties properties, final Clock clock) {
        this.siteAccess = Objects.requireNonNull(siteAccess, "siteAccess must not be null");
        this.schedules = Objects.requireNonNull(schedules, "schedules must not be null");
        this.reports = Objects.requireNonNull(reports, "reports must not be null");
        this.mailer = Objects.requireNonNull(mailer, "mailer must not be null");
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /** The site's schedules; for owners, admins and editors. */
    List<StoredSchedule> list(final UUID userId, final UUID siteId) {
        final ReadableSite site = editable(userId, siteId);
        return schedules.list(siteId, site.organizationId());
    }

    @Transactional
    StoredSchedule create(final UUID userId, final UUID siteId, final ReportScheduleInput input) {
        final ReadableSite site = editable(userId, siteId);
        final Checked checked = check(site, input);
        schedules.lock(siteId);
        if (schedules.count(siteId) >= MAX_SCHEDULES) {
            throw new ReportConflictException("A site has at most " + MAX_SCHEDULES + " report schedules. "
                    + "Delete one to add another.");
        }
        final Instant now = clock.instant();
        final UUID id = schedules.create(siteId, checked.report(), checked.frequency(),
                SchedulePeriods.nextRun(checked.frequency(), ZoneId.of(site.timezone()), now), userId);
        addRecipients(userId, site, id, checked, checked.recipients(), now);
        auditLog.record(Actor.user(userId), "report_schedule.created", Target.of(site.organizationId(), "site",
                siteId), Map.of("report_schedule_id", id.toString()));
        return found(site, id);
    }

    @Transactional
    StoredSchedule update(final UUID userId, final UUID siteId, final UUID scheduleId,
            final ReportScheduleInput input) {
        final ReadableSite site = editable(userId, siteId);
        final StoredSchedule existing = schedules.find(siteId, scheduleId, site.organizationId())
                .orElseThrow(() -> new ReportNotFoundException(NOT_FOUND));
        final Checked checked = check(site, input);
        final Instant now = clock.instant();
        schedules.update(siteId, scheduleId, checked.report(), checked.frequency(),
                SchedulePeriods.nextRun(checked.frequency(), ZoneId.of(site.timezone()), now));
        schedules.removeOtherRecipients(scheduleId, checked.recipients());
        final Set<String> kept = new HashSet<>();
        existing.recipients().forEach(recipient -> kept.add(recipient.email().toLowerCase(Locale.ROOT)));
        addRecipients(userId, site, scheduleId, checked, checked.recipients().stream()
                .filter(email -> !kept.contains(email.toLowerCase(Locale.ROOT))).toList(), now);
        auditLog.record(Actor.user(userId), "report_schedule.updated", Target.of(site.organizationId(), "site",
                siteId), Map.of("report_schedule_id", scheduleId.toString()));
        return found(site, scheduleId);
    }

    @Transactional
    void delete(final UUID userId, final UUID siteId, final UUID scheduleId) {
        final ReadableSite site = editable(userId, siteId);
        if (!schedules.delete(siteId, scheduleId)) {
            throw new ReportNotFoundException(NOT_FOUND);
        }
        auditLog.record(Actor.user(userId), "report_schedule.deleted", Target.of(site.organizationId(), "site",
                siteId), Map.of("report_schedule_id", scheduleId.toString()));
    }

    /**
     * Confirms an address with the token of its confirmation link.
     *
     * @param token the link's token
     * @return what the address now gets
     * @throws ReportNotFoundException if the token is unknown or expired
     */
    @Transactional
    Subscription confirm(final String token) {
        final Instant now = clock.instant();
        return schedules.confirm(hash(token), now, now.minus(properties.confirmationValidity()))
                .orElseThrow(() -> new ReportNotFoundException(LINK_NOT_FOUND));
    }

    /**
     * Stops the emails to an address with the token of an unsubscribe link.
     *
     * @param token the link's token
     * @return what the address no longer gets
     * @throws ReportNotFoundException if the token is unknown
     */
    @Transactional
    Subscription unsubscribe(final String token) {
        return schedules.unsubscribe(token, clock.instant())
                .orElseThrow(() -> new ReportNotFoundException(LINK_NOT_FOUND));
    }

    /** Adds recipients: members as they are, anyone else with a confirmation email in the adder's language. */
    private void addRecipients(final UUID userId, final ReadableSite site, final UUID scheduleId,
            final Checked checked, final List<String> emails, final Instant now) {
        final Map<String, UUID> members = schedules.members(site.organizationId(), emails);
        final String siteName = schedules.siteName(site.siteId());
        for (final String email : emails) {
            final @Nullable UUID member = members.get(email.toLowerCase(Locale.ROOT));
            if (member != null) {
                schedules.addRecipient(scheduleId, email, member, null, null, token());
                continue;
            }
            final String confirmToken = token();
            schedules.addRecipient(scheduleId, email, null, hash(confirmToken), now, token());
            final Language language = schedules.language(userId);
            mailer.send(email, EmailTemplate.REPORT_CONFIRMATION, language, Map.of(
                    "site_name", siteName,
                    "report_name", checked.reportName(),
                    "frequency", ReportDigest.every(checked.frequency(), language),
                    "confirm_url", properties.link("/emails/confirm#token=" + confirmToken),
                    "link_expires", language.time(now.plus(properties.confirmationValidity())
                            .atZone(ZoneOffset.UTC))));
        }
    }

    private StoredSchedule found(final ReadableSite site, final UUID scheduleId) {
        return schedules.find(site.siteId(), scheduleId, site.organizationId())
                .orElseThrow(() -> new ReportNotFoundException(NOT_FOUND));
    }

    private ReadableSite editable(final UUID userId, final UUID siteId) {
        final ReadableSite site = siteAccess.readable(userId, siteId);
        if (!siteAccess.editable(userId, siteId)) {
            throw new ReportForbiddenException("Only owners, admins and editors schedule email reports.");
        }
        return site;
    }

    /** Checks the input, collecting every problem. */
    private Checked check(final ReadableSite site, final ReportScheduleInput input) {
        final List<FieldError> errors = new ArrayList<>();
        @Nullable String reportName = null;
        if (input.standardReport() == null && input.reportId() == null) {
            errors.add(new FieldError("/standard_report", "required",
                    "Send a standard report or the ID of a custom report."));
        } else if (input.standardReport() != null && input.reportId() != null) {
            errors.add(new FieldError("/report_id", FieldError.INVALID_FORMAT,
                    "Send either a standard report or the ID of a custom report, not both."));
        } else if (input.standardReport() != null) {
            reportName = BuiltInReport.parse(input.standardReport().getValue()).title();
        } else {
            reportName = reports.find(site.siteId(), Objects.requireNonNull(input.reportId()))
                    .map(ReportRepository.StoredReport::name).orElse(null);
            if (reportName == null) {
                errors.add(new FieldError("/report_id", "out_of_range",
                        "The site has no custom report with this ID."));
            }
        }
        final List<String> recipients = new ArrayList<>();
        final Set<String> seen = new HashSet<>();
        int index = 0;
        for (final String email : input.recipients()) {
            final String pointer = RECIPIENTS + "/" + index++;
            final @Nullable String address = address(email);
            if (address == null) {
                errors.add(new FieldError(pointer, FieldError.INVALID_FORMAT, "Not a single valid email address."));
            } else if (!seen.add(address.toLowerCase(Locale.ROOT))) {
                errors.add(new FieldError(pointer, "duplicate", "The address is listed twice."));
            } else {
                recipients.add(address);
            }
        }
        if (!errors.isEmpty()) {
            throw new ValidationFailedException(errors.toArray(FieldError[]::new));
        }
        return new Checked(input.standardReport() != null
                ? new ScheduledReport(input.standardReport().getValue(), null)
                : new ScheduledReport(null, input.reportId()), Objects.requireNonNull(reportName),
                input.frequency().getValue(), recipients);
    }

    /** The address alone: one mailbox without a display name, as the Mail module accepts it; {@code null} if not. */
    private static @Nullable String address(final String email) {
        try {
            final InternetAddress parsed = new InternetAddress(email.strip(), true);
            parsed.validate();
            return parsed.getPersonal() != null || parsed.isGroup() ? null : parsed.getAddress();
        } catch (final AddressException exception) {
            return null;
        }
    }

    /** How often a frequency sends, as in "You get this email every week". */
    static String every(final String frequency) {
        return ReportDigest.every(frequency, Language.EN);
    }

    /** A new token for a link: 32 random bytes, Base64URL without padding (43 characters). */
    static String token() {
        final byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** The SHA-256 hash of a token, as {@code confirm_token_hash} stores it. */
    static byte[] hash(final String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

    /**
     * Checked input.
     *
     * @param report what the schedule sends
     * @param reportName the report's name
     * @param frequency the frequency
     * @param recipients the addresses, without display names or duplicates
     */
    private record Checked(ScheduledReport report, String reportName, String frequency, List<String> recipients) {
    }
}

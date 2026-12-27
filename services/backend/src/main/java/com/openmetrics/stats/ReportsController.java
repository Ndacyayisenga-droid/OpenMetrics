package com.openmetrics.stats;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.api.ReportsApi;
import com.openmetrics.api.model.Report;
import com.openmetrics.api.model.ReportInput;
import com.openmetrics.api.model.ExportFrequency;
import com.openmetrics.api.model.ReportList;
import com.openmetrics.api.model.ReportRecipient;
import com.openmetrics.api.model.ReportSchedule;
import com.openmetrics.api.model.ReportScheduleInput;
import com.openmetrics.api.model.ReportScheduleList;
import com.openmetrics.api.model.StandardReport;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.stats.ReportRepository.StoredReport;
import com.openmetrics.stats.ReportScheduleRepository.StoredSchedule;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Reports endpoints of the contract ({@link ReportsApi}): list, save, read, change and delete a site's custom
 * reports, and schedule standard and custom reports as emails ({@link ReportSchedules}). Their numbers come from the
 * Stats API ({@code getReportResults}, {@link StatsController}). The {@code Idempotency-Key} header is handled before
 * the request gets here (identity module).
 */
@RestController
@OnlyInRoles(Role.APP)
class ReportsController implements ReportsApi {

    private final UserProfiles userProfiles;

    private final Reports reports;

    private final ReportSchedules schedules;

    ReportsController(final UserProfiles userProfiles, final Reports reports, final ReportSchedules schedules) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.reports = Objects.requireNonNull(reports, "reports must not be null");
        this.schedules = Objects.requireNonNull(schedules, "schedules must not be null");
    }

    @Override
    public ResponseEntity<ReportList> listReports(final UUID siteId) {
        return ResponseEntity.ok(new ReportList(reports.list(userProfiles.current().id(), siteId).stream()
                .map(listed -> report(listed.report(), listed.editable())).toList()));
    }

    @Override
    public ResponseEntity<Report> getReport(final UUID siteId, final UUID reportId) {
        final Reports.ListedReport listed = reports.get(userProfiles.current().id(), siteId, reportId);
        return ResponseEntity.ok(report(listed.report(), listed.editable()));
    }

    @Override
    public ResponseEntity<Report> createReport(final UUID siteId, final ReportInput reportInput,
            final @Nullable String idempotencyKey) {
        final StoredReport created = reports.create(userProfiles.current().id(), siteId, reportInput.name(),
                reportInput.definition());
        return ResponseEntity.status(HttpStatus.CREATED).body(report(created, true));
    }

    @Override
    public ResponseEntity<Report> updateReport(final UUID siteId, final UUID reportId, final ReportInput reportInput,
            final @Nullable String idempotencyKey) {
        final StoredReport updated = reports.update(userProfiles.current().id(), siteId, reportId,
                reportInput.name(), reportInput.definition());
        return ResponseEntity.ok(report(updated, true));
    }

    @Override
    public ResponseEntity<Void> deleteReport(final UUID siteId, final UUID reportId,
            final @Nullable String idempotencyKey) {
        reports.delete(userProfiles.current().id(), siteId, reportId);
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<ReportScheduleList> listReportSchedules(final UUID siteId) {
        return ResponseEntity.ok(new ReportScheduleList(schedules.list(userProfiles.current().id(), siteId).stream()
                .map(ReportsController::schedule).toList()));
    }

    @Override
    public ResponseEntity<ReportSchedule> createReportSchedule(final UUID siteId,
            final ReportScheduleInput reportScheduleInput, final @Nullable String idempotencyKey) {
        return ResponseEntity.status(HttpStatus.CREATED).body(schedule(
                schedules.create(userProfiles.current().id(), siteId, reportScheduleInput)));
    }

    @Override
    public ResponseEntity<ReportSchedule> updateReportSchedule(final UUID siteId, final UUID reportScheduleId,
            final ReportScheduleInput reportScheduleInput, final @Nullable String idempotencyKey) {
        return ResponseEntity.ok(schedule(schedules.update(userProfiles.current().id(), siteId, reportScheduleId,
                reportScheduleInput)));
    }

    @Override
    public ResponseEntity<Void> deleteReportSchedule(final UUID siteId, final UUID reportScheduleId,
            final @Nullable String idempotencyKey) {
        schedules.delete(userProfiles.current().id(), siteId, reportScheduleId);
        return ResponseEntity.noContent().build();
    }

    private static ReportSchedule schedule(final StoredSchedule schedule) {
        final @Nullable String standard = schedule.report().standard();
        return new ReportSchedule(schedule.id(), schedule.siteId(),
                standard == null ? null : StandardReport.fromValue(standard), schedule.report().reportId(),
                schedule.reportName(), ExportFrequency.fromValue(schedule.frequency()),
                schedule.recipients().stream().map(recipient -> new ReportRecipient(recipient.email(),
                        ReportRecipient.StatusEnum.valueOf(recipient.status().name()))).toList(),
                schedule.nextRunAt().atOffset(ZoneOffset.UTC),
                schedule.lastSentAt() == null ? null : schedule.lastSentAt().atOffset(ZoneOffset.UTC),
                schedule.createdAt().atOffset(ZoneOffset.UTC), schedule.updatedAt().atOffset(ZoneOffset.UTC));
    }

    private static Report report(final StoredReport report, final boolean editable) {
        return new Report(report.id(), report.name(), ReportDefinitions.write(report.spec()), editable,
                report.createdAt().atOffset(ZoneOffset.UTC), report.updatedAt().atOffset(ZoneOffset.UTC));
    }
}

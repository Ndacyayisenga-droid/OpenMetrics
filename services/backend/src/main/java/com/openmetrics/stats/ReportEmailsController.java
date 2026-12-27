package com.openmetrics.stats;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.api.ReportEmailsApi;
import com.openmetrics.api.model.ExportFrequency;
import com.openmetrics.api.model.ReportEmailSubscription;
import com.openmetrics.api.model.ReportEmailToken;
import com.openmetrics.stats.ReportScheduleRepository.Subscription;
import java.util.Objects;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The links of scheduled report emails ({@link ReportEmailsApi}): confirming an address and unsubscribing. They need
 * no sign-in (paths under {@code /api/v1/public/}, opened by the identity module); the token is the authorization.
 */
@RestController
@OnlyInRoles(Role.APP)
class ReportEmailsController implements ReportEmailsApi {

    private final ReportSchedules schedules;

    ReportEmailsController(final ReportSchedules schedules) {
        this.schedules = Objects.requireNonNull(schedules, "schedules must not be null");
    }

    @Override
    public ResponseEntity<ReportEmailSubscription> confirmReportEmails(final ReportEmailToken reportEmailToken) {
        return ResponseEntity.ok(subscription(schedules.confirm(reportEmailToken.token())));
    }

    @Override
    public ResponseEntity<ReportEmailSubscription> unsubscribeReportEmails(final ReportEmailToken reportEmailToken) {
        return ResponseEntity.ok(subscription(schedules.unsubscribe(reportEmailToken.token())));
    }

    private static ReportEmailSubscription subscription(final Subscription subscription) {
        return new ReportEmailSubscription(subscription.email(), subscription.siteName(), subscription.reportName(),
                ExportFrequency.fromValue(subscription.frequency()), subscription.unsubscribed()
                        ? ReportEmailSubscription.StatusEnum.UNSUBSCRIBED : ReportEmailSubscription.StatusEnum.ACTIVE);
    }
}

package com.openmetrics.stats;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.api.AlertsApi;
import com.openmetrics.api.model.AlertRule;
import com.openmetrics.api.model.AlertRuleInput;
import com.openmetrics.api.model.AlertRuleList;
import com.openmetrics.api.model.AlertRuleMetric;
import com.openmetrics.api.model.AlertRuleType;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.stats.AlertRuleRepository.StoredRule;
import com.openmetrics.stats.AlertRuleRepository.Type;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Alerts endpoints of the contract ({@link AlertsApi}): list, add and delete a site's alert rules. The
 * {@code Idempotency-Key} header is handled before the request gets here (identity module).
 */
@RestController
@OnlyInRoles(Role.APP)
class AlertsController implements AlertsApi {

    private final UserProfiles userProfiles;

    private final AlertRules rules;

    AlertsController(final UserProfiles userProfiles, final AlertRules rules) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.rules = Objects.requireNonNull(rules, "rules must not be null");
    }

    @Override
    public ResponseEntity<AlertRuleList> listAlertRules(final UUID siteId) {
        return ResponseEntity.ok(new AlertRuleList(rules.list(userProfiles.current().id(), siteId).stream()
                .map(AlertsController::rule).toList()));
    }

    @Override
    public ResponseEntity<AlertRule> createAlertRule(final UUID siteId, final AlertRuleInput alertRuleInput,
            final @Nullable String idempotencyKey) {
        final @Nullable AlertRuleMetric metric = alertRuleInput.metric();
        return ResponseEntity.status(HttpStatus.CREATED).body(rule(rules.create(userProfiles.current().id(), siteId,
                Type.of(alertRuleInput.type().getValue()), metric == null ? null : metric.getValue(),
                alertRuleInput.goalId(), alertRuleInput.threshold())));
    }

    @Override
    public ResponseEntity<Void> deleteAlertRule(final UUID siteId, final UUID alertRuleId,
            final @Nullable String idempotencyKey) {
        rules.delete(userProfiles.current().id(), siteId, alertRuleId);
        return ResponseEntity.noContent().build();
    }

    private static AlertRule rule(final StoredRule rule) {
        final @Nullable String metric = rule.metric();
        return new AlertRule(rule.id(), AlertRuleType.fromValue(rule.type().apiName()),
                metric == null ? null : AlertRuleMetric.fromValue(metric), rule.goalId(), rule.threshold(),
                rule.createdAt().atOffset(ZoneOffset.UTC));
    }
}

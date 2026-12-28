package com.openmetrics.stats;

import com.openmetrics.FieldError;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.audit.Actor;
import com.openmetrics.audit.AuditLog;
import com.openmetrics.audit.Target;
import com.openmetrics.sites.SiteAccess;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import com.openmetrics.stats.AlertRuleRepository.StoredRule;
import com.openmetrics.stats.AlertRuleRepository.Type;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A site's alert rules (feature C8): every member can read them; owners, admins and editors add and delete them. The
 * checks run in the worker ({@link AlertChecks}).
 */
@Service
@OnlyInRoles(Role.APP)
class AlertRules {

    /** A site has at most this many rules (contracts/openapi.yaml, {@code AlertRuleList.data}). */
    static final int MAX_RULES = 20;

    /** The largest threshold of a traffic rule, in percent. */
    static final int MAX_TRAFFIC_PERCENT = 1000;

    /** A drop cannot be more than all of the traffic. */
    static final int MAX_DROP_PERCENT = 100;

    /** The metrics of a traffic rule (contracts/openapi.yaml, {@code AlertRuleMetric}). */
    static final Set<String> METRICS = Set.of("visitors", "pageviews");

    private static final String OUT_OF_RANGE = "out_of_range";

    private final SiteAccess siteAccess;

    private final AlertRuleRepository rules;

    private final GoalRepository goals;

    private final AuditLog auditLog;

    AlertRules(final SiteAccess siteAccess, final AlertRuleRepository rules, final GoalRepository goals,
            final AuditLog auditLog) {
        this.siteAccess = Objects.requireNonNull(siteAccess, "siteAccess must not be null");
        this.rules = Objects.requireNonNull(rules, "rules must not be null");
        this.goals = Objects.requireNonNull(goals, "goals must not be null");
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog must not be null");
    }

    /** The rules of a site the user can read, oldest first. */
    List<StoredRule> list(final UUID userId, final UUID siteId) {
        siteAccess.readable(userId, siteId);
        return rules.list(siteId);
    }

    /**
     * Adds a rule.
     *
     * @throws ValidationFailedException if the rule does not fit its type
     * @throws AlertRuleConflictException if the site has {@link #MAX_RULES} rules
     */
    @Transactional
    StoredRule create(final UUID userId, final UUID siteId, final Type type, final @Nullable String metric,
            final @Nullable UUID goalId, final int threshold) {
        final ReadableSite site = editable(userId, siteId);
        check(siteId, type, metric, goalId, threshold);
        rules.lock(siteId);
        if (rules.count(siteId) >= MAX_RULES) {
            throw new AlertRuleConflictException("A site has at most " + MAX_RULES
                    + " alert rules. Delete one to add another.");
        }
        final StoredRule created = rules.create(siteId, type, metric, goalId, threshold, userId);
        record(userId, site, "alert_rule.created", created.id());
        return created;
    }

    /** Deletes a rule; the notifications it sent are kept. */
    @Transactional
    void delete(final UUID userId, final UUID siteId, final UUID ruleId) {
        final ReadableSite site = editable(userId, siteId);
        if (!rules.delete(siteId, ruleId)) {
            throw new AlertRuleNotFoundException("No alert rule with this ID.");
        }
        record(userId, site, "alert_rule.deleted", ruleId);
    }

    private void check(final UUID siteId, final Type type, final @Nullable String metric,
            final @Nullable UUID goalId, final int threshold) {
        if (threshold < 1) {
            throw invalid("/threshold", "The threshold is at least 1.");
        }
        if (type == Type.GOAL_BELOW) {
            if (metric != null) {
                throw invalid("/metric", "A goal rule has a goal, not a metric.");
            }
            if (goalId == null) {
                throw new ValidationFailedException(new FieldError("/goal_id", "required",
                        "A goal rule needs a goal."));
            }
            if (goals.find(siteId, goalId).isEmpty()) {
                throw invalid("/goal_id", "The site has no goal with this ID.");
            }
            return;
        }
        if (goalId != null) {
            throw invalid("/goal_id", "A traffic rule has a metric, not a goal.");
        }
        if (metric == null) {
            throw new ValidationFailedException(new FieldError("/metric", "required",
                    "A traffic rule needs a metric: visitors or pageviews."));
        }
        if (!METRICS.contains(metric)) {
            throw invalid("/metric", "The metric is visitors or pageviews.");
        }
        final int max = type == Type.TRAFFIC_DROP ? MAX_DROP_PERCENT : MAX_TRAFFIC_PERCENT;
        if (threshold > max) {
            throw invalid("/threshold", "The threshold of this rule is a percentage from 1 to " + max + ".");
        }
    }

    private ReadableSite editable(final UUID userId, final UUID siteId) {
        final ReadableSite site = siteAccess.readable(userId, siteId);
        if (!siteAccess.editable(userId, siteId)) {
            throw new AlertRuleForbiddenException("Only owners, admins and editors can change alert rules.");
        }
        return site;
    }

    private void record(final UUID userId, final ReadableSite site, final String action, final UUID ruleId) {
        auditLog.record(Actor.user(userId), action, Target.of(site.organizationId(), "site", site.siteId()),
                Map.of("alert_rule_id", ruleId.toString()));
    }

    private static ValidationFailedException invalid(final String pointer, final String detail) {
        return new ValidationFailedException(new FieldError(pointer, OUT_OF_RANGE, detail));
    }
}

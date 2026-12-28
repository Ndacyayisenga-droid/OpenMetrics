package com.openmetrics.teams;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.audit.Actor;
import com.openmetrics.audit.AuditLog;
import com.openmetrics.audit.Target;
import com.openmetrics.identity.SessionsEnded;
import com.openmetrics.organizations.OrganizationMfaRequirementChanged;
import java.util.Map;
import java.util.Objects;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records the account security actions of C5 in the audit log: {@code organization.mfa_requirement_changed} in the
 * organization's log, in the changing transaction, and {@code session.ended} as a record of the user's own, without an
 * organization. Lives here for the same reason as {@link OrganizationCreationAudit}.
 */
@Component
@OnlyInRoles(Role.APP)
class AccountSecurityAudit {

    private final AuditLog auditLog;

    AccountSecurityAudit(final AuditLog auditLog) {
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog must not be null");
    }

    @EventListener
    void record(final OrganizationMfaRequirementChanged event) {
        auditLog.record(Actor.user(event.userId()), "organization.mfa_requirement_changed",
                Target.of(event.organizationId(), "organization", event.organizationId()),
                Map.of("require_mfa", Boolean.toString(event.requireMfa())));
    }

    /** Sessions are ended at the identity provider, outside any transaction, so the record gets its own. */
    @EventListener
    @Transactional
    public void record(final SessionsEnded event) {
        auditLog.record(Actor.user(event.userId()), "session.ended", new Target(null, "user", event.userId()),
                Map.of("count", Integer.toString(event.count())));
    }
}

package com.openmetrics.teams;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.audit.Actor;
import com.openmetrics.audit.AuditLog;
import com.openmetrics.audit.Target;
import com.openmetrics.organizations.OrganizationCreated;
import com.openmetrics.organizations.OrganizationRenamed;
import java.util.Map;
import java.util.Objects;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Records {@code organization.created} in the new organization's audit log, in the creating transaction, and
 * {@code organization.renamed} in the renaming one. Lives here
 * because the Audit module depends on the Organizations module, which therefore cannot write audit records itself.
 */
@Component
@OnlyInRoles(Role.APP)
class OrganizationCreationAudit {

    private final AuditLog auditLog;

    OrganizationCreationAudit(final AuditLog auditLog) {
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog must not be null");
    }

    @EventListener
    void record(final OrganizationCreated event) {
        auditLog.record(Actor.user(event.userId()), "organization.created",
                Target.of(event.organizationId(), "organization", event.organizationId()), Map.of());
    }

    @EventListener
    void record(final OrganizationRenamed event) {
        auditLog.record(Actor.user(event.userId()), "organization.renamed",
                Target.of(event.organizationId(), "organization", event.organizationId()), Map.of());
    }
}

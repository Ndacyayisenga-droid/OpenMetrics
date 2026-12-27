package com.openmetrics.audit;

import com.openmetrics.FieldError;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.PageCursor;
import com.openmetrics.Role;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.api.AuditLogApi;
import com.openmetrics.api.model.AuditActor;
import com.openmetrics.api.model.AuditRecord;
import com.openmetrics.api.model.AuditRecordPage;
import com.openmetrics.api.model.AuditTarget;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.organizations.Authorization;
import com.openmetrics.organizations.OrganizationRole;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Audit log endpoint of the contract ({@link AuditLogApi}): owners and admins read their organization's audit
 * records, newest first, with filters and cursor pagination. Members of other organizations get {@code 404}, viewers
 * {@code 403}.
 */
@RestController
@OnlyInRoles(Role.APP)
class AuditLogController implements AuditLogApi {

    private final UserProfiles userProfiles;

    private final Authorization authorization;

    private final AuditRecords records;

    private final Clock clock;

    AuditLogController(final UserProfiles userProfiles, final Authorization authorization, final AuditRecords records,
            final Clock clock) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.authorization = Objects.requireNonNull(authorization, "authorization must not be null");
        this.records = Objects.requireNonNull(records, "records must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public ResponseEntity<AuditRecordPage> listAuditRecords(final UUID organizationId, final @Nullable String action,
            final @Nullable String targetType, final @Nullable UUID targetId, final @Nullable UUID actorId,
            final @Nullable OffsetDateTime from, final @Nullable OffsetDateTime to, final Integer limit,
            final @Nullable String cursor) {
        authorization.authorize(userProfiles.current().id(), organizationId, OrganizationRole::canReadAuditLog);
        if (from != null && to != null && !from.isBefore(to)) {
            throw new ValidationFailedException(new FieldError("#/query/to", "out_of_range", "Must be after from."));
        }
        final Instant now = clock.instant();
        final UUID afterId = cursor == null ? null : PageCursor.parse(cursor, now).lastId();
        final AuditRecords.Filter filter = new AuditRecords.Filter(action, targetType, targetId, actorId,
                from == null ? null : from.toInstant(), to == null ? null : to.toInstant());
        final List<AuditRecords.Row> rows = records.page(organizationId, filter, afterId, limit + 1);
        final List<AuditRecords.Row> page = rows.subList(0, Math.min(limit, rows.size()));
        final String nextCursor = rows.size() > limit ? new PageCursor(page.getLast().id(), now).encode() : null;
        return ResponseEntity.ok(new AuditRecordPage(page.stream().map(AuditLogController::toApi).toList(),
                nextCursor));
    }

    private static AuditRecord toApi(final AuditRecords.Row row) {
        return new AuditRecord(row.id(), row.occurredAt().atOffset(ZoneOffset.UTC),
                new AuditActor(AuditActor.TypeEnum.fromValue(row.actorType()), row.actorId(),
                        "user".equals(row.actorType()) ? row.actorName() : null),
                row.action(), new AuditTarget(row.targetType(), row.targetId()), row.details(), row.requestId());
    }
}

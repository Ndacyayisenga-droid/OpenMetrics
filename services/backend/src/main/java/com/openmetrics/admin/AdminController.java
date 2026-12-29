package com.openmetrics.admin;

import com.openmetrics.FieldError;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.api.admin.AbuseApi;
import com.openmetrics.api.admin.AuditApi;
import com.openmetrics.api.admin.OrganizationsApi;
import com.openmetrics.api.admin.PlansApi;
import com.openmetrics.api.admin.StaffApi;
import com.openmetrics.api.admin.SupportApi;
import com.openmetrics.api.admin.model.AbuseCategory;
import com.openmetrics.api.admin.model.AbuseFlag;
import com.openmetrics.api.admin.model.AbuseFlagInput;
import com.openmetrics.api.admin.model.AdminAccountDeletion;
import com.openmetrics.api.admin.model.AdminAuditEntry;
import com.openmetrics.api.admin.model.AdminAuditList;
import com.openmetrics.api.admin.model.AdminEntitlement;
import com.openmetrics.api.admin.model.AdminMember;
import com.openmetrics.api.admin.model.AdminPlan;
import com.openmetrics.api.admin.model.AdminPlanDetail;
import com.openmetrics.api.admin.model.AdminPlanList;
import com.openmetrics.api.admin.model.AdminQuota;
import com.openmetrics.api.admin.model.AdminSite;
import com.openmetrics.api.admin.model.AdminSupportGrant;
import com.openmetrics.api.admin.model.AdminSuspension;
import com.openmetrics.api.admin.model.OrganizationDetail;
import com.openmetrics.api.admin.model.OrganizationSearchResult;
import com.openmetrics.api.admin.model.OrganizationSummary;
import com.openmetrics.api.admin.model.PlanOverrideInput;
import com.openmetrics.api.admin.model.PlanRef;
import com.openmetrics.api.admin.model.ReasonInput;
import com.openmetrics.api.admin.model.StaffMember;
import com.openmetrics.api.admin.model.SupportBreakdown;
import com.openmetrics.api.admin.model.SupportBreakdownRowsInner;
import com.openmetrics.api.admin.model.SupportOverview;
import com.openmetrics.api.admin.model.SupportRange;
import com.openmetrics.api.admin.model.SuspensionInput;
import com.openmetrics.plans.Allowance;
import com.openmetrics.plans.Entitlements;
import com.openmetrics.plans.Feature;
import com.openmetrics.plans.Plan;
import com.openmetrics.plans.PlanOverride;
import com.openmetrics.plans.PlanOverrides;
import com.openmetrics.plans.Subscriptions;
import com.openmetrics.privacy.AccountDeletionCancellations;
import com.openmetrics.sites.SiteAccess;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import com.openmetrics.stats.SupportStats;
import com.openmetrics.support.SupportGrant;
import com.openmetrics.support.SupportGrants;
import com.openmetrics.support.Suspension;
import com.openmetrics.support.Suspensions;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Admin API (contracts/admin-openapi.yaml): customer lookup with account metadata, plan and limit overrides, abuse
 * flags and suspensions, a site's analytics while its organization has granted support access, and the admin audit. Security ({@link AdminSecurityConfiguration}) lets only staff tokens with a second factor
 * and a staff role through; each operation checks the role it needs here. Every operation describes what it did for
 * the audit ({@link AdminAudit#describe}); writes record their reason.
 */
@RestController
@OnlyInRoles(Role.APP)
class AdminController implements StaffApi, OrganizationsApi, PlansApi, AbuseApi, SupportApi, AuditApi {

    /** The audit targets one can filter by. */
    static final Set<String> TARGET_TYPES = Set.of("organization", "plan_override", "abuse_flag", "suspension", "site",
            "deletion_request", "search");

    private final AdminProperties properties;

    private final AdminRepository repository;

    private final AdminAudit audit;

    private final Entitlements entitlements;

    private final PlanOverrides overrides;

    private final Subscriptions subscriptions;

    private final SupportGrants grants;

    private final Suspensions suspensions;

    private final SiteAccess siteAccess;

    private final SupportStats supportStats;

    private final AccountDeletionCancellations accountDeletions;

    private final Clock clock;

    @Autowired
    AdminController(final AdminProperties properties, final AdminRepository repository, final AdminAudit audit,
            final Entitlements entitlements, final PlanOverrides overrides, final Subscriptions subscriptions,
            final SupportGrants grants, final Suspensions suspensions, final SiteAccess siteAccess,
            final SupportStats supportStats, final AccountDeletionCancellations accountDeletions, final Clock clock) {
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
        this.audit = Objects.requireNonNull(audit, "audit must not be null");
        this.entitlements = Objects.requireNonNull(entitlements, "entitlements must not be null");
        this.overrides = Objects.requireNonNull(overrides, "overrides must not be null");
        this.subscriptions = Objects.requireNonNull(subscriptions, "subscriptions must not be null");
        this.grants = Objects.requireNonNull(grants, "grants must not be null");
        this.suspensions = Objects.requireNonNull(suspensions, "suspensions must not be null");
        this.siteAccess = Objects.requireNonNull(siteAccess, "siteAccess must not be null");
        this.supportStats = Objects.requireNonNull(supportStats, "supportStats must not be null");
        this.accountDeletions = Objects.requireNonNull(accountDeletions, "accountDeletions must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public ResponseEntity<StaffMember> getStaffMember() {
        final Staff staff = require(StaffRole.SUPPORT);
        AdminAudit.describe("staff.viewed", "staff", staff.subject(), null);
        return ResponseEntity.ok(new StaffMember(staff.subject(), staff.email(), staff.name(),
                staff.roles().stream().sorted()
                        .map(role -> com.openmetrics.api.admin.model.StaffRole.fromValue(role.value())).toList()));
    }

    @Override
    public ResponseEntity<OrganizationSearchResult> searchOrganizations(final String q) {
        require(StaffRole.SUPPORT);
        AdminAudit.describe("organization.searched", "search", q.strip(), null);
        final List<OrganizationSummary> found = repository.search(q).stream()
                .map(organization -> {
                    final Plan plan = entitlements.currentPlan(organization.id());
                    return new OrganizationSummary(organization.id(), organization.name(),
                            offset(organization.createdAt()), new PlanRef(plan.id(), plan.name()),
                            organization.members(), organization.sites(), organization.openAbuseFlags());
                }).toList();
        return ResponseEntity.ok(new OrganizationSearchResult(found));
    }

    @Override
    public ResponseEntity<OrganizationDetail> getOrganizationAccount(final UUID organizationId) {
        require(StaffRole.SUPPORT);
        AdminAudit.describe("organization.viewed", "organization", organizationId.toString(), null);
        final AdminRepository.Organization organization = organization(organizationId);
        final Plan plan = entitlements.currentPlan(organizationId);
        final Plan subscribed = entitlements.subscriptionPlan(organizationId);
        final LocalDate today = today();
        final List<PlanOverride> all = overrides.list(organizationId);
        final List<AdminRepository.Member> members = repository.members(organizationId);
        final Map<UUID, AccountDeletionCancellations.Pending> deletions =
                accountDeletions.pending(members.stream().map(AdminRepository.Member::userId).toList());
        return ResponseEntity.ok(new OrganizationDetail(organization.id(), organization.name(),
                offset(organization.createdAt()), organization.requireMfa(),
                members.stream().map(member -> member(member, deletions.get(member.userId()))).toList(),
                repository.sites(organizationId).stream().map(site -> new AdminSite(site.id(), site.name(),
                        AdminSite.StatusEnum.fromValue(site.status()), offset(site.createdAt()), site.hostnames()))
                        .toList(),
                new AdminPlan(plan.id(), plan.name(), entitlements(plan),
                        new PlanRef(subscribed.id(), subscribed.name()),
                        all.stream().anyMatch(override -> override.inForceOn(today))),
                repository.quotas(organizationId).stream().map(quota -> new AdminQuota(
                        AdminQuota.ScopeEnum.fromValue(quota.scope()), AdminQuota.StateEnum.fromValue(quota.state()),
                        quota.events(), quota.allowance(), quota.periodStartsOn(), quota.periodEndsOn(),
                        offset(quota.graceEndsAt()))).toList(),
                all.stream().map(override -> override(override, today)).toList(),
                repository.flags(organizationId).stream().map(AdminController::flag).toList(),
                grants.inForce(organizationId).stream().map(grant -> new AdminSupportGrant(grant.id(),
                        grant.siteId(), grant.note(), offset(grant.createdAt()), offset(grant.expiresAt()))).toList(),
                suspensions.list(organizationId).stream().map(AdminController::suspension).toList()));
    }

    @Override
    public ResponseEntity<SupportOverview> getSupportOverview(final UUID organizationId, final UUID siteId,
            final SupportRange range) {
        final Staff staff = require(StaffRole.SUPPORT);
        AdminAudit.describe("support.viewed", "site", siteId.toString(), null);
        organization(organizationId);
        final ReadableSite site = siteAccess.readableInOrganization(organizationId, siteId);
        final SupportGrant grant = grants.requireInForce(organizationId, siteId);
        // Recorded before anything is read: a view the customer cannot see in their audit log never happens.
        grants.recordView(grant, siteId, staff.actorId(), "overview:" + range.getValue());
        final SupportStats.Overview overview = supportStats.overview(site, range.getValue());
        return ResponseEntity.ok(new SupportOverview(siteId, overview.from(), overview.to(), grant.id(),
                Objects.requireNonNull(offset(grant.expiresAt())), overview.visitors(), overview.visits(),
                overview.pageviews(), overview.bounceRate(), overview.visitDuration(),
                overview.breakdowns().stream().map(breakdown -> new SupportBreakdown(
                        SupportBreakdown.DimensionEnum.fromValue(breakdown.dimension()),
                        breakdown.rows().stream().map(row -> new SupportBreakdownRowsInner(row.value(),
                                row.visitors(), row.pageviews())).toList())).toList()));
    }

    @Override
    public ResponseEntity<Void> cancelAccountDeletion(final UUID requestId, final ReasonInput input) {
        final Staff staff = require(StaffRole.SUPPORT);
        final String reason = reason(input.reason(), "/reason");
        AdminAudit.describe("account_deletion.cancelled", "deletion_request", requestId.toString(), reason);
        return switch (accountDeletions.cancel(requestId, staff.actorId())) {
            case CANCELLED -> ResponseEntity.noContent().build();
            case NOT_FOUND -> throw new AdminNotFoundException("No account deletion with this ID.");
            case TOO_LATE -> throw new AdminConflictException("The account deletion can no longer be cancelled: its "
                    + "grace period has passed and the account's sites are being deleted, or it was already cancelled.");
        };
    }

    @Override
    public ResponseEntity<AdminSuspension> createSuspension(final UUID organizationId, final SuspensionInput input) {
        final Staff staff = require(StaffRole.ADMIN);
        final String reason = reason(input.reason(), "/reason");
        AdminAudit.describe("suspension.created", input.siteId() == null ? "organization" : "site",
                input.siteId() == null ? organizationId.toString() : input.siteId().toString(), reason);
        organization(organizationId);
        final String notice = reason(input.notice(), "/notice");
        return ResponseEntity.status(HttpStatus.CREATED).body(suspension(suspensions.suspend(organizationId,
                input.siteId(), reason, notice, input.abuseFlagId(),
                new Suspensions.StaffMember(staff.actorId(), staff.label()))));
    }

    @Override
    public ResponseEntity<AdminSuspension> liftSuspension(final UUID suspensionId, final ReasonInput input) {
        final Staff staff = require(StaffRole.ADMIN);
        final String reason = reason(input.reason(), "/reason");
        AdminAudit.describe("suspension.lifted", "suspension", suspensionId.toString(), reason);
        return ResponseEntity.ok(suspension(suspensions.lift(suspensionId, reason,
                new Suspensions.StaffMember(staff.actorId(), staff.label()))));
    }

    @Override
    public ResponseEntity<com.openmetrics.api.admin.model.PlanOverride> createPlanOverride(final UUID organizationId,
            final PlanOverrideInput input) {
        final Staff staff = require(StaffRole.ADMIN);
        final String reason = reason(input.reason(), "/reason");
        AdminAudit.describe("plan_override.created", "organization", organizationId.toString(), reason);
        organization(organizationId);
        final Feature feature = validate(input);
        final PlanOverride override = overrides.grant(organizationId, input.planId(), feature, input.quantity(),
                input.endsOn(), reason, staff.label());
        return ResponseEntity.status(HttpStatus.CREATED).body(override(override, today()));
    }

    @Override
    public ResponseEntity<com.openmetrics.api.admin.model.PlanOverride> revokePlanOverride(final UUID organizationId,
            final UUID overrideId, final ReasonInput input) {
        final Staff staff = require(StaffRole.ADMIN);
        final String reason = reason(input.reason(), "/reason");
        AdminAudit.describe("plan_override.revoked", "plan_override", overrideId.toString(), reason);
        final PlanOverride override = overrides.revoke(organizationId, overrideId, staff.label())
                .orElseThrow(() -> new AdminNotFoundException("No override with this ID."));
        return ResponseEntity.ok(override(override, today()));
    }

    @Override
    public ResponseEntity<AbuseFlag> createAbuseFlag(final UUID organizationId, final AbuseFlagInput input) {
        final Staff staff = require(StaffRole.SUPPORT);
        final String note = reason(input.note(), "/note");
        AdminAudit.describe("abuse_flag.created", "organization", organizationId.toString(), note);
        organization(organizationId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(flag(repository.flag(organizationId, input.category().getValue(), note, staff.label())));
    }

    @Override
    public ResponseEntity<AbuseFlag> resolveAbuseFlag(final UUID organizationId, final UUID flagId,
            final ReasonInput input) {
        final Staff staff = require(StaffRole.ADMIN);
        final String reason = reason(input.reason(), "/reason");
        AdminAudit.describe("abuse_flag.resolved", "abuse_flag", flagId.toString(), reason);
        return ResponseEntity.ok(flag(repository.resolve(organizationId, flagId, reason, staff.label())
                .orElseThrow(() -> new AdminNotFoundException("No abuse flag with this ID."))));
    }

    @Override
    public ResponseEntity<AdminPlanList> listAdminPlans() {
        require(StaffRole.SUPPORT);
        AdminAudit.describe("plan.listed", "plan", "*", null);
        final String defaultPlan = subscriptions.defaultPlanId().orElse("");
        return ResponseEntity.ok(new AdminPlanList(subscriptions.plans().stream()
                .map(plan -> new AdminPlanDetail(plan.id(), plan.name(), plan.id().equals(defaultPlan),
                        entitlements(plan)))
                .toList()));
    }

    @Override
    public ResponseEntity<AdminAuditList> listAdminAudit(final @Nullable String targetType,
            final @Nullable String targetId, final Integer limit) {
        require(StaffRole.ADMIN);
        if (targetType != null && !TARGET_TYPES.contains(targetType)) {
            throw new ValidationFailedException(new FieldError("#/query/target_type", "invalid_format",
                    "Must be one of " + String.join(", ", TARGET_TYPES.stream().sorted().toList()) + "."));
        }
        AdminAudit.describe("audit.viewed", targetType == null ? "audit" : targetType,
                targetId == null ? "*" : targetId, null);
        return ResponseEntity.ok(new AdminAuditList(audit.latest(targetType, targetId, limit).stream()
                .map(entry -> new AdminAuditEntry(entry.id(), offset(entry.at()), entry.staffEmail(), entry.method(),
                        entry.path(), entry.status(), entry.action(), entry.targetType(), entry.targetId(),
                        entry.reason()))
                .toList()));
    }

    /** The staff member of the call, if their role allows what {@code needed} allows. */
    private Staff require(final StaffRole needed) {
        final Staff staff = Staff.current(properties.identity()).orElseThrow(StaffForbiddenException::new);
        if (!staff.has(needed)) {
            throw new StaffForbiddenException();
        }
        return staff;
    }

    private AdminRepository.Organization organization(final UUID organizationId) {
        return repository.organization(organizationId)
                .orElseThrow(() -> new AdminNotFoundException("No organization with this ID."));
    }

    /** The feature of an override request; checks the fields together. */
    private @Nullable Feature validate(final PlanOverrideInput input) {
        final List<FieldError> errors = new ArrayList<>();
        final boolean plan = input.planId() != null;
        final boolean limit = input.feature() != null;
        if (plan == limit) {
            errors.add(new FieldError("/plan_id", plan ? "invalid_type" : "required",
                    "Give either a plan or a feature, not both."));
        }
        if (plan && !subscriptions.exists(input.planId())) {
            errors.add(new FieldError("/plan_id", "invalid_format", "There is no such plan."));
        }
        if (plan && input.quantity() != null) {
            errors.add(new FieldError("/quantity", "invalid_type", "A plan override has no quantity."));
        }
        final Optional<Feature> feature = Arrays.stream(Feature.values())
                .filter(candidate -> candidate.key().equals(input.feature())).findFirst();
        if (limit && feature.isEmpty()) {
            errors.add(new FieldError("/feature", "invalid_format", "Must be one of "
                    + String.join(", ", Arrays.stream(Feature.values()).map(Feature::key).toList()) + "."));
        }
        final LocalDate today = today();
        if (!input.endsOn().isAfter(today) || input.endsOn().isAfter(today.plusDays(PlanOverrides.MAX_DAYS))) {
            errors.add(new FieldError("/ends_on", "out_of_range",
                    "Must be after today and at most " + PlanOverrides.MAX_DAYS + " days ahead."));
        }
        if (!errors.isEmpty()) {
            throw new ValidationFailedException(errors.toArray(FieldError[]::new));
        }
        return feature.orElse(null);
    }

    /** A reason, stripped; whitespace alone is not one. */
    private static String reason(final String value, final String pointer) {
        final String stripped = value.strip();
        if (stripped.length() < 3) {
            throw new ValidationFailedException(new FieldError(pointer, "required", "Every change needs a reason."));
        }
        return stripped;
    }

    private static List<AdminEntitlement> entitlements(final Plan plan) {
        return plan.entitlements().entrySet().stream()
                .filter(entry -> entry.getValue().included())
                .sorted(Comparator.comparing((Map.Entry<Feature, Allowance> entry) -> entry.getKey().ordinal()))
                .map(entry -> new AdminEntitlement(entry.getKey().key(), entry.getValue().quantity()))
                .toList();
    }

    private static AdminMember member(final AdminRepository.Member member,
            final AccountDeletionCancellations.@Nullable Pending deletion) {
        return new AdminMember(member.userId(), member.email(), member.displayName(),
                AdminMember.RoleEnum.fromValue(member.role()), offset(member.joinedAt()), member.disabled(),
                deletion == null ? null : new AdminAccountDeletion(deletion.requestId(),
                        Objects.requireNonNull(offset(deletion.requestedAt())),
                        Objects.requireNonNull(offset(deletion.cancellableUntil()))));
    }

    private static com.openmetrics.api.admin.model.PlanOverride override(final PlanOverride override,
            final LocalDate today) {
        return new com.openmetrics.api.admin.model.PlanOverride(override.id(), override.planId(),
                override.feature() == null ? null : override.feature().key(), override.quantity(),
                override.startsOn(), override.endsOn(), override.reason(), override.createdBy(),
                offset(override.createdAt()), override.revokedBy(), offset(override.revokedAt()),
                override.inForceOn(today));
    }

    private static AbuseFlag flag(final AdminRepository.AbuseFlag flag) {
        return new AbuseFlag(flag.id(), AbuseCategory.fromValue(flag.category()), flag.note(), flag.createdBy(),
                offset(flag.createdAt()), flag.resolvedBy(), offset(flag.resolvedAt()), flag.resolution());
    }

    private static AdminSuspension suspension(final Suspension suspension) {
        return new AdminSuspension(suspension.id(), suspension.siteId(), suspension.reason(), suspension.notice(),
                suspension.abuseFlagId(), suspension.createdBy(), Objects.requireNonNull(offset(suspension.createdAt())),
                suspension.liftedBy(), offset(suspension.liftedAt()), suspension.liftReason(), suspension.inForce());
    }

    private LocalDate today() {
        return clock.instant().atZone(ZoneOffset.UTC).toLocalDate();
    }

    private static @Nullable OffsetDateTime offset(final @Nullable Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }
}

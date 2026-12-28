package com.openmetrics.plans;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Plan and limit overrides that staff give organizations for a while (docs/ARCHITECTURE.md feature C9): the Admin API
 * calls it, {@link Entitlements} applies them. Giving or revoking one publishes {@link PlanChanged}, so quotas are
 * evaluated again at once.
 */
@Service
public class PlanOverrides {

    /** How far ahead an override may end, in days. */
    public static final int MAX_DAYS = 366;

    private static final Logger LOG = LoggerFactory.getLogger(PlanOverrides.class);

    private final PlanRepository plans;

    private final Entitlements entitlements;

    private final ApplicationEventPublisher events;

    private final Clock clock;

    PlanOverrides(final PlanRepository plans, final Entitlements entitlements, final ApplicationEventPublisher events,
            final Clock clock) {
        this.plans = Objects.requireNonNull(plans, "plans must not be null");
        this.entitlements = Objects.requireNonNull(entitlements, "entitlements must not be null");
        this.events = Objects.requireNonNull(events, "events must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Every override of the organization, newest first.
     *
     * @param organizationId the organization
     * @return its overrides
     */
    public List<PlanOverride> list(final UUID organizationId) {
        return plans.overrides(Objects.requireNonNull(organizationId, "organizationId must not be null"));
    }

    /**
     * Gives the organization a plan or a feature's allowance from today (UTC) until a day.
     *
     * @param organizationId the organization; it must exist
     * @param planId the plan, or null for a limit override
     * @param feature the feature, or null for a plan override
     * @param quantity the feature's limit, or null for no limit; must be null for a plan override
     * @param endsOn the first day without the override: after today, at most {@link #MAX_DAYS} days ahead
     * @param reason why
     * @param by the staff member
     * @return the override
     * @throws IllegalArgumentException if it is neither or both a plan and a limit override, the plan does not exist,
     *         a plan override has a quantity, or {@code endsOn} is out of range
     */
    @Transactional
    public PlanOverride grant(final UUID organizationId, final @Nullable String planId,
            final @Nullable Feature feature, final @Nullable Long quantity, final LocalDate endsOn,
            final String reason, final String by) {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(endsOn, "endsOn must not be null");
        Objects.requireNonNull(reason, "reason must not be null");
        Objects.requireNonNull(by, "by must not be null");
        if ((planId == null) == (feature == null)) {
            throw new IllegalArgumentException("Give either a plan or a feature.");
        }
        if (planId != null && (quantity != null || !plans.exists(planId))) {
            throw new IllegalArgumentException("There is no plan " + planId + ", or a quantity was given with it.");
        }
        if (quantity != null && quantity < 0) {
            throw new IllegalArgumentException("quantity must be at least 0");
        }
        final LocalDate today = today();
        if (!endsOn.isAfter(today) || endsOn.isAfter(today.plusDays(MAX_DAYS))) {
            throw new IllegalArgumentException("endsOn must be after today and at most " + MAX_DAYS + " days ahead.");
        }
        final PlanOverride override =
                plans.insertOverride(organizationId, planId, feature, quantity, today, endsOn, reason, by);
        LOG.info("Override {} for organization {} given by {}", override.id(), organizationId, by);
        changed(organizationId);
        return override;
    }

    /**
     * Ends an override at the start of today (UTC). An override that has ended or was revoked stays as it is.
     *
     * @param organizationId the organization
     * @param id the override
     * @param by the staff member
     * @return the override as it is now, or empty if the organization has no such override
     */
    @Transactional
    public Optional<PlanOverride> revoke(final UUID organizationId, final UUID id, final String by) {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(by, "by must not be null");
        final Optional<PlanOverride> found = plans.lockOverride(organizationId, id);
        if (found.isEmpty()) {
            return found;
        }
        final LocalDate today = today();
        final PlanOverride override = found.get();
        if (override.revokedAt() != null || !override.endsOn().isAfter(today)) {
            return found;
        }
        final LocalDate endsOn = override.startsOn().isAfter(today) ? override.startsOn() : today;
        plans.revokeOverride(id, endsOn, by);
        LOG.info("Override {} for organization {} revoked by {}", id, organizationId, by);
        changed(organizationId);
        return plans.lockOverride(organizationId, id);
    }

    private void changed(final UUID organizationId) {
        events.publishEvent(new PlanChanged(organizationId, entitlements.currentPlan(organizationId).id()));
    }

    private LocalDate today() {
        return clock.instant().atZone(ZoneOffset.UTC).toLocalDate();
    }
}

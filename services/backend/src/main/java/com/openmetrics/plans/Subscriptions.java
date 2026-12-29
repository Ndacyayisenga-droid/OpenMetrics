package com.openmetrics.plans;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Moves organizations between plans, from today (UTC) on: the subscription in force ends and the new plan starts, so
 * each plan counts for the days it was in force (usage periods prorate by day). The billing module calls it when Stripe
 * reports a subscription change; it never names a plan itself, it maps Stripe prices to plan ids.
 */
@Service
public class Subscriptions {

    private static final Logger LOG = LoggerFactory.getLogger(Subscriptions.class);

    private final PlanRepository plans;

    private final ApplicationEventPublisher events;

    private final Clock clock;

    Subscriptions(final PlanRepository plans, final ApplicationEventPublisher events, final Clock clock) {
        this.plans = Objects.requireNonNull(plans, "plans must not be null");
        this.events = Objects.requireNonNull(events, "events must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Whether a plan with this id exists.
     *
     * @param planId the plan's id
     * @return true if it does
     */
    public boolean exists(final String planId) {
        return plans.exists(Objects.requireNonNull(planId, "planId must not be null"));
    }

    /**
     * The plan with this id.
     *
     * @param planId the plan's id
     * @return the plan, or empty if there is none
     */
    public Optional<Plan> plan(final String planId) {
        return plans.plan(Objects.requireNonNull(planId, "planId must not be null"));
    }

    /**
     * Every plan, by id.
     *
     * @return the plans with their entitlements
     */
    public List<Plan> plans() {
        return plans.planIds().stream().map(plans::plan).flatMap(Optional::stream).toList();
    }

    /**
     * The plan new organizations get.
     *
     * @return its id, or empty if there is none
     */
    public Optional<String> defaultPlanId() {
        return plans.defaultPlanId();
    }

    /**
     * The organizations whose subscription today is early access (ADR 022), without the plan overrides staff gave.
     *
     * @return the organizations' ids, empty if none
     */
    public List<UUID> onEarlyAccess() {
        return List.copyOf(plans.organizationsOn(Entitlements.EARLY_ACCESS));
    }

    /**
     * Puts the organization on a plan from today on. Changes nothing if it is already on it; a second change on the
     * same day replaces the first one's plan.
     *
     * @param organizationId the organization
     * @param planId the plan
     * @return true if the plan changed
     * @throws IllegalArgumentException if there is no such plan
     */
    @Transactional
    public boolean change(final UUID organizationId, final String planId) {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(planId, "planId must not be null");
        if (!plans.exists(planId)) {
            throw new IllegalArgumentException("There is no plan " + planId + ".");
        }
        final LocalDate today = clock.instant().atZone(ZoneOffset.UTC).toLocalDate();
        final Optional<PlanRepository.Subscription> current = plans.lockCurrent(organizationId);
        final String before = current.map(PlanRepository.Subscription::planId)
                .orElseGet(() -> plans.defaultPlanId().orElse(""));
        if (before.equals(planId) && current.isPresent()) {
            return false;
        }
        if (current.isPresent() && !current.get().startsOn().isBefore(today)) {
            plans.replaceCurrent(organizationId, planId);
        } else {
            plans.change(organizationId, planId, today);
        }
        LOG.info("Organization {} moved from plan {} to plan {}", organizationId, before, planId);
        events.publishEvent(new PlanChanged(organizationId, planId));
        return true;
    }

    /**
     * Puts the organization on the default plan from today on, for example when its paid subscription ended.
     *
     * @param organizationId the organization
     * @return true if the plan changed
     * @throws IllegalStateException if there is no default plan
     */
    @Transactional
    public boolean changeToDefault(final UUID organizationId) {
        return change(organizationId,
                plans.defaultPlanId().orElseThrow(() -> new IllegalStateException("There is no default plan.")));
    }
}

package com.openmetrics.plans;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * The one place that answers which plan an organization is on, whether it may use a feature and how much of it
 * (docs/ARCHITECTURE.md section 11.3). Feature gates call it instead of checking plans themselves, so cloud plans and
 * self-hosted licences can use the same mechanism (section 18).
 *
 * <p>An organization is on the plan of its subscription in force on a UTC day; on a day without one (before its first
 * subscription) it is on the default plan.
 */
@Service
public class Entitlements {

    private final PlanRepository plans;

    private final Clock clock;

    Entitlements(final PlanRepository plans, final Clock clock) {
        this.plans = Objects.requireNonNull(plans, "plans must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * The plan the organization is on today (UTC).
     *
     * @param organizationId the organization
     * @return its plan
     */
    public Plan currentPlan(final UUID organizationId) {
        final LocalDate today = clock.instant().atZone(ZoneOffset.UTC).toLocalDate();
        return plansInForce(organizationId, today, today).getFirst().plan();
    }

    /**
     * What the organization's current plan includes of a feature.
     *
     * @param organizationId the organization
     * @param feature the feature
     * @return the allowance, {@link Allowance#NONE} if the plan does not include it
     */
    public Allowance allowance(final UUID organizationId, final Feature feature) {
        return currentPlan(organizationId).allowance(feature);
    }

    /**
     * Whether the organization's current plan includes a feature.
     *
     * @param organizationId the organization
     * @param feature the feature
     * @return true if it does
     */
    public boolean allows(final UUID organizationId, final Feature feature) {
        return allowance(organizationId, feature).included();
    }

    /**
     * The plans the organization is on from one UTC day through another, oldest first, together covering every day.
     * Days after today are on the subscription in force today.
     *
     * @param organizationId the organization
     * @param from the first day
     * @param through the last day, included
     * @return the plans in force, at least one
     * @throws IllegalArgumentException if {@code through} is before {@code from}
     * @throws IllegalStateException if a day has no subscription and there is no default plan
     */
    public List<PlanInForce> plansInForce(final UUID organizationId, final LocalDate from, final LocalDate through) {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        if (through.isBefore(from)) {
            throw new IllegalArgumentException("through must not be before from");
        }
        final Map<String, Plan> loaded = new HashMap<>();
        final List<PlanInForce> result = new ArrayList<>();
        LocalDate day = from;
        for (final PlanRepository.Subscription subscription : plans.subscriptions(organizationId, from, through)) {
            if (subscription.startsOn().isAfter(day)) {
                result.add(new PlanInForce(defaultPlan(loaded), day, subscription.startsOn().minusDays(1)));
                day = subscription.startsOn();
            }
            final LocalDate end = subscription.endsOn() == null || subscription.endsOn().isAfter(through)
                    ? through : subscription.endsOn().minusDays(1);
            if (!end.isBefore(day)) {
                result.add(new PlanInForce(plan(loaded, subscription.planId()), day, end));
                day = end.plusDays(1);
            }
        }
        if (!day.isAfter(through)) {
            result.add(new PlanInForce(defaultPlan(loaded), day, through));
        }
        return List.copyOf(result);
    }

    private Plan defaultPlan(final Map<String, Plan> loaded) {
        return plan(loaded, plans.defaultPlanId()
                .orElseThrow(() -> new IllegalStateException("There is no default plan.")));
    }

    private Plan plan(final Map<String, Plan> loaded, final String id) {
        return loaded.computeIfAbsent(id, key -> plans.plan(key)
                .orElseThrow(() -> new IllegalStateException("There is no plan " + key + ".")));
    }
}

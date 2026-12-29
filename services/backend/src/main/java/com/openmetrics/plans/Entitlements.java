package com.openmetrics.plans;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * The one place that answers which plan an organization is on, whether it may use a feature and how much of it
 * (docs/ARCHITECTURE.md section 11.3). Feature gates call it instead of checking plans themselves, so cloud plans and
 * self-hosted licences can use the same mechanism (section 18).
 *
 * <p>An organization is on the plan of its subscription in force on a UTC day; on a day without one (before its first
 * subscription) it is on the default plan. Overrides that staff gave it ({@link PlanOverride}) apply on top: a plan
 * override replaces the plan, a limit override one feature's allowance (after a plan override); of two overrides of the
 * same kind in force on a day, the one given later wins.
 */
@Service
public class Entitlements {

    /** The id of the early-access plan (db/postgres/V44__create_plans.sql). */
    static final String EARLY_ACCESS = "early_access";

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
        final List<PlanInForce> subscribed = subscribed(organizationId, from, through, loaded);
        final List<PlanOverride> overrides = plans.overridesInForce(organizationId, from, through);
        return overrides.isEmpty() ? subscribed : overridden(subscribed, overrides, loaded);
    }

    /**
     * Whether the organization's subscription today is early access (ADR 022), the plan of organizations that signed
     * up before paid plans started; overrides do not count.
     *
     * @param organizationId the organization
     * @return true if it is on early access
     */
    public boolean onEarlyAccess(final UUID organizationId) {
        return EARLY_ACCESS.equals(subscriptionPlan(organizationId).id());
    }

    /**
     * The plan of the organization's subscription today (UTC), without overrides.
     *
     * @param organizationId the organization
     * @return the plan it pays for or was given by its subscription
     */
    public Plan subscriptionPlan(final UUID organizationId) {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        final LocalDate today = clock.instant().atZone(ZoneOffset.UTC).toLocalDate();
        return subscribed(organizationId, today, today, new HashMap<>()).getFirst().plan();
    }

    /** The plans of the subscriptions alone. */
    private List<PlanInForce> subscribed(final UUID organizationId, final LocalDate from, final LocalDate through,
            final Map<String, Plan> loaded) {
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

    /**
     * Applies the overrides to the subscriptions' plans: splits each at the days an override begins or ends, applies
     * those in force, and joins neighbours that end up on the same plan.
     */
    private List<PlanInForce> overridden(final List<PlanInForce> subscribed, final List<PlanOverride> overrides,
            final Map<String, Plan> loaded) {
        final List<PlanInForce> result = new ArrayList<>();
        for (final PlanInForce part : subscribed) {
            final TreeSet<LocalDate> starts = new TreeSet<>();
            starts.add(part.from());
            for (final PlanOverride override : overrides) {
                for (final LocalDate boundary : List.of(override.startsOn(), override.endsOn())) {
                    if (boundary.isAfter(part.from()) && !boundary.isAfter(part.through())) {
                        starts.add(boundary);
                    }
                }
            }
            for (final LocalDate start : starts) {
                final LocalDate next = starts.higher(start);
                final LocalDate end = next == null ? part.through() : next.minusDays(1);
                final Plan plan = apply(part.plan(), overrides.stream().filter(o -> o.inForceOn(start)).toList(),
                        loaded);
                final PlanInForce last = result.isEmpty() ? null : result.getLast();
                if (last != null && last.plan().equals(plan) && last.through().plusDays(1).equals(start)) {
                    result.set(result.size() - 1, new PlanInForce(plan, last.from(), end));
                } else {
                    result.add(new PlanInForce(plan, start, end));
                }
            }
        }
        return List.copyOf(result);
    }

    /** A plan with the overrides in force applied; {@code inForce} is oldest first. */
    private Plan apply(final Plan subscribed, final List<PlanOverride> inForce, final Map<String, Plan> loaded) {
        Plan plan = subscribed;
        for (final PlanOverride override : inForce) {
            if (override.planId() != null) {
                plan = plan(loaded, override.planId());
            }
        }
        final Map<Feature, Allowance> entitlements = new EnumMap<>(Feature.class);
        entitlements.putAll(plan.entitlements());
        boolean changed = false;
        for (final PlanOverride override : inForce) {
            if (override.feature() != null) {
                entitlements.put(override.feature(), new Allowance(true, override.quantity()));
                changed = true;
            }
        }
        return changed ? new Plan(plan.id(), plan.name(), entitlements) : plan;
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

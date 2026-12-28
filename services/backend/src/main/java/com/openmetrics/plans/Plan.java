package com.openmetrics.plans;

import java.util.Map;
import java.util.Objects;

/**
 * A plan with its entitlements.
 *
 * @param id the plan's id, for example {@code early_access}
 * @param name its name
 * @param entitlements the features it includes, with their limits
 */
public record Plan(String id, String name, Map<Feature, Allowance> entitlements) {

    /**
     * Checks and copies the arguments.
     *
     * @throws NullPointerException if an argument is null
     */
    public Plan {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(name, "name must not be null");
        entitlements = Map.copyOf(Objects.requireNonNull(entitlements, "entitlements must not be null"));
    }

    /**
     * What the plan includes of a feature.
     *
     * @param feature the feature
     * @return its allowance, {@link Allowance#NONE} if not included
     */
    public Allowance allowance(final Feature feature) {
        return entitlements.getOrDefault(Objects.requireNonNull(feature, "feature must not be null"), Allowance.NONE);
    }
}

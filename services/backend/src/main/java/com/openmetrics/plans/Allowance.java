package com.openmetrics.plans;

import org.jspecify.annotations.Nullable;

/**
 * What a plan includes of a feature.
 *
 * @param included whether the plan includes the feature at all
 * @param quantity the limit, or null for no limit (or a feature without a number); null if not included
 */
public record Allowance(boolean included, @Nullable Long quantity) {

    /** A feature the plan does not include. */
    public static final Allowance NONE = new Allowance(false, null);

    /** A feature the plan includes without a limit. */
    public static final Allowance UNLIMITED = new Allowance(true, null);

    /**
     * Checks the arguments.
     *
     * @throws IllegalArgumentException if the quantity is negative, or given for a feature that is not included
     */
    public Allowance {
        if (quantity != null && (quantity < 0 || !included)) {
            throw new IllegalArgumentException("quantity must be at least 0, and only given if included");
        }
    }

    /**
     * An included feature with a limit.
     *
     * @param quantity the limit
     * @return the allowance
     */
    public static Allowance of(final long quantity) {
        return new Allowance(true, quantity);
    }

    /**
     * The most a caller may have: the plan's limit, but never more than a technical limit (for example the contract's
     * longest list); 0 if the feature is not included.
     *
     * @param technicalLimit the technical limit
     * @return the effective limit
     */
    public long limit(final long technicalLimit) {
        if (!included) {
            return 0;
        }
        return quantity == null ? technicalLimit : Math.min(quantity, technicalLimit);
    }
}

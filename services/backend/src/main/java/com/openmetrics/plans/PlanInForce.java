package com.openmetrics.plans;

import java.time.LocalDate;
import java.util.Objects;

/**
 * A plan an organization was or will be on from one UTC day through another.
 *
 * @param plan the plan
 * @param from the first day
 * @param through the last day, included
 */
public record PlanInForce(Plan plan, LocalDate from, LocalDate through) {

    /**
     * Checks the arguments.
     *
     * @throws NullPointerException if an argument is null
     * @throws IllegalArgumentException if {@code through} is before {@code from}
     */
    public PlanInForce {
        Objects.requireNonNull(plan, "plan must not be null");
        Objects.requireNonNull(from, "from must not be null");
        Objects.requireNonNull(through, "through must not be null");
        if (through.isBefore(from)) {
            throw new IllegalArgumentException("through must not be before from");
        }
    }

    /**
     * Whether the plan is in force on a day.
     *
     * @param day the day
     * @return true from {@code from} through {@code through}
     */
    public boolean covers(final LocalDate day) {
        return !day.isBefore(from) && !day.isAfter(through);
    }
}

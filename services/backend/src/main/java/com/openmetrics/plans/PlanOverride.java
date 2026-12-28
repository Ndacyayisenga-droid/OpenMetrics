package com.openmetrics.plans;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A plan, or one feature's allowance, that staff gave an organization for a while on top of its subscription
 * ({@code plan_overrides}, docs/ARCHITECTURE.md feature C9). {@link Entitlements} applies it on every day from
 * {@code startsOn} until the day before {@code endsOn}.
 *
 * @param id the override
 * @param organizationId the organization
 * @param planId the plan the organization is on, or null for a limit override
 * @param feature the feature whose allowance changes, or null for a plan override
 * @param quantity the feature's new limit, or null for no limit; always null for a plan override
 * @param startsOn the first UTC day
 * @param endsOn the first UTC day without it; equal to {@code startsOn} if it was revoked on the day it began
 * @param reason why staff gave it
 * @param createdBy the staff member who gave it
 * @param createdAt when
 * @param revokedBy the staff member who revoked it, or null
 * @param revokedAt when, or null
 */
public record PlanOverride(UUID id, UUID organizationId, @Nullable String planId, @Nullable Feature feature,
        @Nullable Long quantity, LocalDate startsOn, LocalDate endsOn, String reason, String createdBy,
        Instant createdAt, @Nullable String revokedBy, @Nullable Instant revokedAt) {

    /**
     * Checks the arguments.
     *
     * @throws NullPointerException if a required argument is null
     * @throws IllegalArgumentException if it is neither or both a plan and a limit override, or ends before it starts
     */
    public PlanOverride {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(startsOn, "startsOn must not be null");
        Objects.requireNonNull(endsOn, "endsOn must not be null");
        Objects.requireNonNull(reason, "reason must not be null");
        Objects.requireNonNull(createdBy, "createdBy must not be null");
        Objects.requireNonNull(createdAt, "createdAt must not be null");
        if ((planId == null) == (feature == null)) {
            throw new IllegalArgumentException("An override has either a plan or a feature");
        }
        if (planId != null && quantity != null) {
            throw new IllegalArgumentException("A plan override has no quantity");
        }
        if (endsOn.isBefore(startsOn)) {
            throw new IllegalArgumentException("endsOn must not be before startsOn");
        }
    }

    /**
     * Whether the override is in force on a day.
     *
     * @param day the UTC day
     * @return true from {@code startsOn} until the day before {@code endsOn}
     */
    public boolean inForceOn(final LocalDate day) {
        return !day.isBefore(startsOn) && day.isBefore(endsOn);
    }
}

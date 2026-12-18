package com.openmetrics.audit;

import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * The resource an audited action was taken on, and the organization it belongs to.
 *
 * @param organizationId the organization the action belongs to; {@code null} for actions outside an organization
 * @param type the kind of resource in lowercase snake case, for example {@code site} or {@code deletion_request}
 * @param id the resource; {@code null} if the action is about the kind of resource as a whole
 */
public record Target(@Nullable UUID organizationId, String type, @Nullable UUID id) {

    private static final Pattern TYPE = Pattern.compile("[a-z][a-z0-9_]*");

    /**
     * Checks the type's format (the same rule as the {@code audit_log} table).
     *
     * @throws IllegalArgumentException if the type is not lowercase snake case or longer than 50 characters
     */
    public Target {
        Objects.requireNonNull(type, "type must not be null");
        if (type.length() > 50 || !TYPE.matcher(type).matches()) {
            throw new IllegalArgumentException("A target type is lowercase snake case, at most 50 characters: " + type);
        }
    }

    /**
     * Returns a resource of an organization.
     *
     * @param organizationId the organization
     * @param type the kind of resource
     * @param id the resource
     * @return the target
     */
    public static Target of(final UUID organizationId, final String type, final UUID id) {
        return new Target(Objects.requireNonNull(organizationId, "organizationId must not be null"), type,
                Objects.requireNonNull(id, "id must not be null"));
    }
}

package com.openmetrics.organizations;

import java.util.Objects;

/**
 * A member's role in an organization (PostgreSQL {@code memberships.role}) and the authorization decisions it
 * grants (contracts/openapi.yaml, "Authorization"). Every decision is an exhaustive {@code switch}, so a new role
 * (Phase 5 adds {@code editor}) cannot be added without deciding what it may do.
 */
public enum OrganizationRole {

    /** Everything an admin can do, and manages the organization itself (name, members, deletion). */
    OWNER("owner"),

    /** Reads, creates and changes sites. */
    ADMIN("admin"),

    /** Reads the organization, its sites and their settings. */
    VIEWER("viewer");

    private final String value;

    OrganizationRole(final String value) {
        this.value = value;
    }

    /**
     * Returns the role stored as {@code value}.
     *
     * @param value the stored value, for example {@code owner}
     * @return the role
     * @throws IllegalArgumentException if no role has this value
     */
    public static OrganizationRole of(final String value) {
        Objects.requireNonNull(value, "value must not be null");
        for (final OrganizationRole role : values()) {
            if (role.value.equals(value)) {
                return role;
            }
        }
        throw new IllegalArgumentException("Unknown organization role: " + value);
    }

    /**
     * Returns the value stored in the database and used in the API.
     *
     * @return the value, for example {@code owner}
     */
    public String value() {
        return value;
    }

    /**
     * Whether the role may read the organization's sites, their settings and their statistics.
     *
     * @return {@code true} for every role
     */
    public boolean canReadSite() {
        return switch (this) {
            case OWNER, ADMIN, VIEWER -> true;
        };
    }

    /**
     * Whether the role may create sites and change their settings, hostnames and tracking keys.
     *
     * @return {@code true} for owners and admins
     */
    public boolean canManageSite() {
        return switch (this) {
            case OWNER, ADMIN -> true;
            case VIEWER -> false;
        };
    }

    /**
     * Whether the role may read the organization's audit records.
     *
     * @return {@code true} for owners and admins
     */
    public boolean canReadAuditLog() {
        return switch (this) {
            case OWNER, ADMIN -> true;
            case VIEWER -> false;
        };
    }

    /**
     * Whether the role may manage the organization itself: rename or delete it, manage its members and delete
     * its sites.
     *
     * @return {@code true} for owners only
     */
    public boolean canManageOrganization() {
        return switch (this) {
            case OWNER -> true;
            case ADMIN, VIEWER -> false;
        };
    }
}

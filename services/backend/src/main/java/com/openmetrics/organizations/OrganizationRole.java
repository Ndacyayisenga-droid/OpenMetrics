package com.openmetrics.organizations;

import java.util.Objects;

/**
 * A member's role in an organization (PostgreSQL {@code memberships.role}) and the authorization decisions it
 * grants (contracts/openapi.yaml, "Authorization"). Every decision is an exhaustive {@code switch}, so a new role
 * cannot be added without deciding what it may do. The roles are ordered from the most to the least access.
 */
public enum OrganizationRole {

    /** Everything an admin can do, and manages the organization itself (name, members, deletion). */
    OWNER("owner"),

    /** Reads, creates and changes sites, their settings, keys, sharing and data. */
    ADMIN("admin"),

    /** Reads everything a viewer can and changes the analysis: goals, funnels, report schedules, and anyone's reports,
     * segments and annotations. */
    EDITOR("editor"),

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
            case OWNER, ADMIN, EDITOR, VIEWER -> true;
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
            case EDITOR, VIEWER -> false;
        };
    }

    /**
     * Whether the role may change a site's analysis: goals, funnels and report schedules, and the reports, segments
     * and annotations of other members (every member may change their own).
     *
     * @return {@code true} for owners, admins and editors
     */
    public boolean canEditAnalysis() {
        return switch (this) {
            case OWNER, ADMIN, EDITOR -> true;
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
            case EDITOR, VIEWER -> false;
        };
    }

    /**
     * Whether the role may manage the organization's members: invite people, change members' roles and remove
     * members. Only owners may make or remove owners ({@link #includes}).
     *
     * @return {@code true} for owners and admins
     */
    public boolean canManageMembers() {
        return switch (this) {
            case OWNER, ADMIN -> true;
            case EDITOR, VIEWER -> false;
        };
    }

    /**
     * Whether the role grants at least everything the other role does, such as an admin inviting an editor.
     *
     * @param other the other role
     * @return {@code true} if this role is the other role or one with more access
     */
    public boolean includes(final OrganizationRole other) {
        Objects.requireNonNull(other, "other must not be null");
        return rank() >= other.rank();
    }

    private int rank() {
        return switch (this) {
            case OWNER -> 3;
            case ADMIN -> 2;
            case EDITOR -> 1;
            case VIEWER -> 0;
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
            case ADMIN, EDITOR, VIEWER -> false;
        };
    }
}

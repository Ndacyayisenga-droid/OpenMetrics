package com.openmetrics.admin;

import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/** A staff role of the Admin API (contracts/admin-openapi.yaml, {@code x-staff-role}), from the least access. */
enum StaffRole {

    /** Looks up organizations and flags abuse. */
    SUPPORT,

    /** Also gives and revokes overrides, resolves flags and reads the admin audit. */
    ADMIN;

    /** The role's name in tokens and the contract. */
    String value() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Whether this role allows what {@code needed} allows. */
    boolean includes(final StaffRole needed) {
        return compareTo(Objects.requireNonNull(needed, "needed must not be null")) >= 0;
    }

    /** The role with a name, case ignored. */
    static Optional<StaffRole> of(final String value) {
        return Arrays.stream(values()).filter(role -> role.value().equalsIgnoreCase(value)).findFirst();
    }
}

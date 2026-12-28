/**
 * The Ingest module: the tracking endpoint (<code>/t/v1</code>): protocol validation, abuse controls, enrichment, visitor hashing, event storage through <code>EventWriter</code> and response codes.
 *
 * <p>Enabled in the roles {@link com.openmetrics.Role#INGEST} (and {@link com.openmetrics.Role#ALL}).
 *
 * <p>It is kept extractable (section 5.3): it may use other modules only through the {@code sites :: tracking-keys},
 * {@code privacy :: salts} and {@code schemas :: lookup} named interfaces, holds no dashboard state and shares no transactions with other modules.
 *
 * <p>Public types in this package are the module's published interface; subpackages are internal
 * unless they are a named interface. See docs/ARCHITECTURE.md, section 5.3.
 */
@ApplicationModule(
        displayName = "Ingest",
        allowedDependencies = {"sites :: tracking-keys", "privacy :: salts", "schemas :: lookup", "keys",
                "usage :: quotas"})
@NullMarked
package com.openmetrics.ingest;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;

/**
 * The Usage module: the usage ledger: the daily metering job and reconciliation.
 *
 * <p>Enabled in the roles {@link com.openelements.openmetrics.Role#APP}, {@link com.openelements.openmetrics.Role#WORKER} (and {@link com.openelements.openmetrics.Role#ALL}).
 *
 * <p>Public types in this package are the module's published interface; subpackages are internal
 * unless they are a named interface. See docs/ARCHITECTURE.md, section 5.3.
 */
@ApplicationModule(displayName = "Usage")
@NullMarked
package com.openelements.openmetrics.usage;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;

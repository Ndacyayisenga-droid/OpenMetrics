/**
 * The Usage module: the usage ledger (the daily metering job and reconciliation), billing periods and quotas.
 *
 * <p>Enabled in the roles {@link com.openmetrics.Role#APP}, {@link com.openmetrics.Role#WORKER} and
 * {@link com.openmetrics.Role#INGEST} (and {@link com.openmetrics.Role#ALL}); in the ingest role only the named
 * interface {@code quotas} loads, which ingest asks whether an organization's events are refused.
 *
 * <p>Public types in this package are the module's published interface; subpackages are internal
 * unless they are a named interface. See docs/ARCHITECTURE.md, section 5.3.
 */
@ApplicationModule(displayName = "Usage")
@NullMarked
package com.openmetrics.usage;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;

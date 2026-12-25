/**
 * The Diagnostics module: the rejected and warned events that ingest recorded in the ClickHouse table
 * {@code ingest_diagnostics}, with their reason codes, for 14 days (docs/ARCHITECTURE.md feature D4), and the
 * data-quality view of an environment: its stored, warned, rejected and duplicate events per event name, next to the
 * usage ledger's metered days (feature D10).
 *
 * <p>Enabled in the role {@link com.openmetrics.Role#APP} (and {@link com.openmetrics.Role#ALL}).
 *
 * <p>Public types in this package are the module's published interface; subpackages are internal
 * unless they are a named interface. See docs/ARCHITECTURE.md, section 5.3.
 */
@ApplicationModule(displayName = "Diagnostics")
@NullMarked
package com.openmetrics.diagnostics;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;

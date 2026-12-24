/**
 * The Operations module: error tracking (errors and alerts sent to a Sentry-compatible service, without IP addresses,
 * headers or request data) and the operational alerts on the tracking endpoint, the usage ledger and the disk
 * (docs/ARCHITECTURE.md sections 15.2 and 17; docs/operations.md).
 *
 * <p>Enabled in every role: each instance reports its own errors and judges its own counters, so the tracking
 * alerts come from the instances that receive events.
 *
 * <p>Public types in this package are the module's published interface; subpackages are internal
 * unless they are a named interface. See docs/ARCHITECTURE.md, section 5.3.
 */
@ApplicationModule(displayName = "Operations")
@NullMarked
package com.openmetrics.operations;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;

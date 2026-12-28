/**
 * The Plans module: plans, their entitlements and each organization's subscriptions (docs/ARCHITECTURE.md section
 * 11.3, features C6 and C7). {@link com.openmetrics.plans.Entitlements} is the one place that answers whether an
 * organization may use a feature and how much of it: every feature gate and allowance goes through it.
 *
 * <p>Enabled in the roles {@link com.openmetrics.Role#APP} (the feature gates and the usage API) and
 * {@link com.openmetrics.Role#WORKER} (the usage periods), and {@link com.openmetrics.Role#ALL}.
 *
 * <p>Public types in this package are the module's published interface; subpackages are internal
 * unless they are a named interface. See docs/ARCHITECTURE.md, section 5.3.
 */
@ApplicationModule(displayName = "Plans")
@NullMarked
package com.openmetrics.plans;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;

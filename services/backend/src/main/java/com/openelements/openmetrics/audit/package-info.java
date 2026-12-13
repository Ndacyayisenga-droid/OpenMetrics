/**
 * The Audit module: audit records.
 *
 * <p>Enabled in the roles {@link com.openelements.openmetrics.Role#APP}, {@link com.openelements.openmetrics.Role#WORKER} (and {@link com.openelements.openmetrics.Role#ALL}).
 *
 * <p>Public types in this package are the module's published interface; subpackages are internal
 * unless they are a named interface. See docs/ARCHITECTURE.md, section 5.3.
 */
@ApplicationModule(displayName = "Audit")
@NullMarked
package com.openelements.openmetrics.audit;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;

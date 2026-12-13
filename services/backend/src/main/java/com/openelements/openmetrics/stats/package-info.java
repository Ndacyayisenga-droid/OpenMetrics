/**
 * The Stats module: the query builder, metric definitions and rollup jobs.
 *
 * <p>Enabled in the roles {@link com.openelements.openmetrics.Role#APP}, {@link com.openelements.openmetrics.Role#WORKER} (and {@link com.openelements.openmetrics.Role#ALL}).
 *
 * <p>Public types in this package are the module's published interface; subpackages are internal
 * unless they are a named interface. See docs/ARCHITECTURE.md, section 5.3.
 */
@ApplicationModule(displayName = "Stats")
@NullMarked
package com.openelements.openmetrics.stats;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;

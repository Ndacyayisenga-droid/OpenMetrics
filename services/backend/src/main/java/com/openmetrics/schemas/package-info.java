/**
 * The Schemas module: the event schema registry, with each event name's properties, their types, which are required
 * and which values are allowed, in versions (docs/ARCHITECTURE.md, section D2).
 *
 * <p>Enabled in the role {@link com.openmetrics.Role#APP} (and {@link com.openmetrics.Role#ALL}).
 *
 * <p>Public types in this package are the module's published interface; subpackages are internal
 * unless they are a named interface. See docs/ARCHITECTURE.md, section 5.3.
 */
@ApplicationModule(displayName = "Schemas")
@NullMarked
package com.openmetrics.schemas;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;

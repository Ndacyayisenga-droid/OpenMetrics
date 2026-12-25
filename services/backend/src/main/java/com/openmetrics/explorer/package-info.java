/**
 * The Event Explorer module: the raw events of a site as stored in the ClickHouse table {@code events}, newest first,
 * and a stream of new events as server-sent events, backed by short-interval polling of each watched site and
 * environment (docs/ARCHITECTURE.md feature D1 and section 10.1).
 *
 * <p>Enabled in the role {@link com.openmetrics.Role#APP} (and {@link com.openmetrics.Role#ALL}).
 *
 * <p>Public types in this package are the module's published interface; subpackages are internal
 * unless they are a named interface. See docs/ARCHITECTURE.md, section 5.3.
 */
@ApplicationModule(displayName = "Event Explorer")
@NullMarked
package com.openmetrics.explorer;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;

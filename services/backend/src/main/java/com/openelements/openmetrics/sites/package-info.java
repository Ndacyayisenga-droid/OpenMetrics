/**
 * The Sites module: sites, hostnames, timezones and tracking keys.
 *
 * <p>Enabled in the roles {@link com.openelements.openmetrics.Role#APP}, {@link com.openelements.openmetrics.Role#INGEST} (and {@link com.openelements.openmetrics.Role#ALL}).
 *
 * <p>Runs in the ingest role too, because ingest resolves tracking keys through the {@code tracking-keys} named interface.
 *
 * <p>Public types in this package are the module's published interface; subpackages are internal
 * unless they are a named interface. See docs/ARCHITECTURE.md, section 5.3.
 */
@ApplicationModule(displayName = "Sites")
@NullMarked
package com.openelements.openmetrics.sites;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;

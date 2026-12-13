/**
 * The Organizations module: organizations, memberships, roles and authorization decisions.
 *
 * <p>Enabled in the roles {@link com.openelements.openmetrics.Role#APP} (and {@link com.openelements.openmetrics.Role#ALL}).
 *
 * <p>Public types in this package are the module's published interface; subpackages are internal
 * unless they are a named interface. See docs/ARCHITECTURE.md, section 5.3.
 */
@ApplicationModule(displayName = "Organizations")
@NullMarked
package com.openelements.openmetrics.organizations;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;

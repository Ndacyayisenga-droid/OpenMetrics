/**
 * The Identity module: the OIDC resource server, user profile mapping and the identity-provider admin integration.
 *
 * <p>Enabled in the roles {@link com.openmetrics.Role#APP} (and {@link com.openmetrics.Role#ALL}).
 *
 * <p>Public types in this package are the module's published interface; subpackages are internal
 * unless they are a named interface. See docs/ARCHITECTURE.md, section 5.3.
 */
@ApplicationModule(displayName = "Identity")
@NullMarked
package com.openmetrics.identity;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;

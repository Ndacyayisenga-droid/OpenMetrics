/**
 * The Admin module: the Admin API for staff (docs/ARCHITECTURE.md feature C9, sections 10.1 and 15;
 * contracts/admin-openapi.yaml). Staff look up organizations, give plan and limit overrides and flag abuse, signed in
 * with the staff identity provider and a second factor; every call is recorded in {@code admin_audit}.
 *
 * <p>Enabled in the roles {@link com.openmetrics.Role#APP} (the API on its own port, {@code openmetrics.admin.port})
 * and {@link com.openmetrics.Role#WORKER} (the audit cleanup), and {@link com.openmetrics.Role#ALL}.
 *
 * <p>Public types in this package are the module's published interface; subpackages are internal
 * unless they are a named interface. See docs/ARCHITECTURE.md, section 5.3.
 */
@ApplicationModule(displayName = "Admin")
@NullMarked
package com.openmetrics.admin;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;

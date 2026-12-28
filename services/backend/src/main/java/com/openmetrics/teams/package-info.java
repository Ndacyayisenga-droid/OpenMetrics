/**
 * The Teams module: an organization's members and invitations (docs/ARCHITECTURE.md feature C4). Owners and admins
 * invite people by email with a role, change members' roles and remove members; every change is audited.
 *
 * <p>Enabled in the roles {@link com.openmetrics.Role#APP} (the endpoints) and {@link com.openmetrics.Role#WORKER}
 * (the cleanup of ended invitations), and {@link com.openmetrics.Role#ALL}.
 *
 * <p>Public types in this package are the module's published interface; subpackages are internal
 * unless they are a named interface. See docs/ARCHITECTURE.md, section 5.3.
 */
@ApplicationModule(displayName = "Teams")
@NullMarked
package com.openmetrics.teams;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;

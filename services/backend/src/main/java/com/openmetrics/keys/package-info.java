/**
 * The API keys module: an organization's secret API keys ({@code om_sk_...}) with their scopes, rotation and
 * revocation, and the authentication of a presented key (docs/ARCHITECTURE.md feature D7 and section 10.2).
 *
 * <p>Enabled in the roles {@link com.openmetrics.Role#APP} and {@link com.openmetrics.Role#INGEST} (and
 * {@link com.openmetrics.Role#ALL}): ingest checks the keys of server requests; the Management API's endpoints run in
 * the app role only.
 *
 * <p>Public types in this package are the module's published interface; subpackages are internal
 * unless they are a named interface. See docs/ARCHITECTURE.md, section 5.3.
 */
@ApplicationModule(displayName = "API keys")
@NullMarked
package com.openmetrics.keys;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;

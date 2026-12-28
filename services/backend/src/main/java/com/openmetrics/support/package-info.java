/**
 * The Support module: consented support access and abuse suspensions (docs/ARCHITECTURE.md feature C9, section 15).
 *
 * <p>An owner grants Open Metrics staff read-only access to the analytics of one site, or of every site of the
 * organization, for at most seven days ({@link com.openmetrics.support.SupportGrants}); staff read data through the
 * Admin API only while such a grant is in force, and every view is recorded in the organization's audit log. Staff
 * suspend the event collection of a site or of a whole organization for abuse
 * ({@link com.openmetrics.support.Suspensions}); the owners are notified, and ingest refuses the events
 * ({@code 403 ingest_suspended}) through the tracking-key lookup of the sites module.
 *
 * <p>Enabled in the role {@link com.openmetrics.Role#APP} (and {@link com.openmetrics.Role#ALL}).
 *
 * <p>Public types in this package are the module's published interface; subpackages are internal
 * unless they are a named interface. See docs/ARCHITECTURE.md, section 5.3.
 */
@ApplicationModule(displayName = "Support")
@NullMarked
package com.openmetrics.support;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;

/**
 * Named interface {@code tracking-keys} of the sites module. Resolving a tracking key to its site, environment, allowed hostnames, timezone and exclusions; the interface the ingest module uses (behind its own short-lived cache).
 */
@NamedInterface("tracking-keys")
@NullMarked
package com.openmetrics.sites.trackingkeys;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.NamedInterface;

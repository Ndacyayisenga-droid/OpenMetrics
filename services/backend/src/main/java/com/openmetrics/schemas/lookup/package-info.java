/**
 * Named interface {@code lookup} of the schemas module: reading one version of an event schema as the rules an event
 * is checked against. The interface the ingest module uses (behind its own short-lived cache).
 */
@NamedInterface("lookup")
@NullMarked
package com.openmetrics.schemas.lookup;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.NamedInterface;

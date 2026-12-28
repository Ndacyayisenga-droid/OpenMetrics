/**
 * Named interface {@code quotas} of the usage module: whether an organization's events of an environment are refused at
 * the hard limit of its plan; the interface the ingest module uses (docs/ARCHITECTURE.md section 11.3).
 */
@NamedInterface("quotas")
@NullMarked
package com.openmetrics.usage.quotas;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.NamedInterface;

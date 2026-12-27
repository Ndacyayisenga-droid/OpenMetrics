/**
 * The Jobs module: background jobs with retries and a visible history, stored in PostgreSQL (ADR 021).
 *
 * <p>Other modules enqueue jobs with {@link com.openmetrics.jobs.JobQueue} and run them with a
 * {@link com.openmetrics.jobs.JobHandler} bean. Enabled in the roles {@link com.openmetrics.Role#APP} (to enqueue)
 * and {@link com.openmetrics.Role#WORKER} (to run them), and {@link com.openmetrics.Role#ALL}.
 *
 * <p>Public types in this package are the module's published interface; subpackages are internal
 * unless they are a named interface. See docs/ARCHITECTURE.md, section 5.3.
 */
@ApplicationModule(displayName = "Jobs")
@NullMarked
package com.openmetrics.jobs;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;

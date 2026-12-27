/**
 * The Object storage module: files in an S3-compatible bucket (docs/ARCHITECTURE.md, Phase 4), such as data exports
 * and, later, imports.
 *
 * <p>Other modules use {@link com.openmetrics.storage.ObjectStorage}. Every object of a site lies under
 * {@code sites/<site id>/}, so deleting a site removes all of them ({@link ObjectStorage#deleteSite}). The bucket and
 * its credentials come only from the environment; without them the module is off and {@link ObjectStorage#enabled()}
 * is {@code false}.
 *
 * <p>Enabled in the roles {@link com.openmetrics.Role#APP} and {@link com.openmetrics.Role#WORKER}, and
 * {@link com.openmetrics.Role#ALL}.
 *
 * <p>Public types in this package are the module's published interface; subpackages are internal unless they are a
 * named interface. See docs/ARCHITECTURE.md, section 5.3.
 */
@ApplicationModule(displayName = "Object storage")
@NullMarked
package com.openmetrics.storage;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;

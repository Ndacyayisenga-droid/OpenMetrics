/**
 * The Privacy module: retention enforcement, the deletion lifecycle and visitor-hashing salts.
 *
 * <p>Enabled in the roles {@link com.openmetrics.Role#APP}, {@link com.openmetrics.Role#INGEST}, {@link com.openmetrics.Role#WORKER} (and {@link com.openmetrics.Role#ALL}).
 *
 * <p>Runs in the ingest role too, because ingest hashes visitors with the salts of the {@code salts} named interface.
 *
 * <p>Public types in this package are the module's published interface; subpackages are internal
 * unless they are a named interface. See docs/ARCHITECTURE.md, section 5.3.
 */
@ApplicationModule(displayName = "Privacy")
@NullMarked
package com.openmetrics.privacy;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;

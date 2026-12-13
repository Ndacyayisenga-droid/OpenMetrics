/**
 * The Privacy module: retention enforcement, the deletion lifecycle and visitor-hashing salts.
 *
 * <p>Enabled in the roles {@link com.openelements.openmetrics.Role#APP}, {@link com.openelements.openmetrics.Role#INGEST}, {@link com.openelements.openmetrics.Role#WORKER} (and {@link com.openelements.openmetrics.Role#ALL}).
 *
 * <p>Runs in the ingest role too, because ingest hashes visitors with the salts of the {@code salts} named interface.
 *
 * <p>Public types in this package are the module's published interface; subpackages are internal
 * unless they are a named interface. See docs/ARCHITECTURE.md, section 5.3.
 */
@ApplicationModule(displayName = "Privacy")
@NullMarked
package com.openelements.openmetrics.privacy;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;

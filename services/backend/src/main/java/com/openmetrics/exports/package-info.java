/**
 * The Exports module: full exports of a site's raw events or sessions as CSV or Parquet files (docs/ARCHITECTURE.md
 * P6), downloaded through links that expire.
 *
 * <p>Owners and admins create exports through the Management API ({@code /api/v1/sites/{site_id}/exports}). An
 * {@code export} job (Jobs module) has ClickHouse write the file straight into object storage (Object storage
 * module), and the requester gets an email (Mail module) when it is ready. Files are deleted after
 * {@code openmetrics.exports.retention}, and with the site.
 *
 * <p>Enabled in the roles {@link com.openmetrics.Role#APP} (the API) and {@link com.openmetrics.Role#WORKER} (the
 * jobs), and {@link com.openmetrics.Role#ALL}.
 *
 * <p>Public types in this package are the module's published interface; subpackages are internal unless they are a
 * named interface. See docs/ARCHITECTURE.md, section 5.3.
 */
@ApplicationModule(displayName = "Exports")
@NullMarked
package com.openmetrics.exports;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;

/**
 * The Imports module: history from Google Analytics 4 and CSV files (docs/ARCHITECTURE.md P7 and section 8, import
 * staging tables).
 *
 * <p>Owners and admins create an import through the Management API ({@code /api/v1/sites/{site_id}/imports}),
 * upload the file to object storage (Object storage module) through a presigned link, and start it. An
 * {@code import} job (Jobs module) reads the file row by row, maps each row with the Ingest module's
 * {@link com.openmetrics.ingest.EventImports} into the ClickHouse table {@code import_staging}, and copies the rows
 * into {@code events} only when every row is valid. Otherwise nothing is added. Imported events carry their import's
 * ID ({@code events.import_id}); retention and deletion requests apply to them like to tracked events.
 *
 * <p>Enabled in the roles {@link com.openmetrics.Role#APP} (the API) and {@link com.openmetrics.Role#WORKER} (the
 * jobs), and {@link com.openmetrics.Role#ALL}.
 */
@ApplicationModule(displayName = "Imports")
@NullMarked
package com.openmetrics.imports;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;

package com.openmetrics.exports;

import com.openmetrics.api.model.ExportDataset;
import com.openmetrics.api.model.ExportFormat;
import com.openmetrics.api.model.ExportFrequency;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * An export schedule, as stored in {@code export_schedules}.
 *
 * @param id the schedule
 * @param organizationId the site's organization
 * @param siteId the site
 * @param createdBy who created it and gets each run's email, or {@code null} once their account is deleted
 * @param dataset {@code events} or {@code sessions}
 * @param format {@code csv} or {@code parquet}
 * @param environment one environment, or {@code null} for all
 * @param frequency {@code daily}, {@code weekly} or {@code monthly}
 * @param nextRunAt when the next export is created
 * @param lastExportId the export of the last run, or {@code null}
 * @param createdAt when it was created
 */
record ExportSchedule(UUID id, UUID organizationId, UUID siteId, @Nullable UUID createdBy, String dataset,
        String format, @Nullable String environment, String frequency, Instant nextRunAt, @Nullable UUID lastExportId,
        Instant createdAt) {

    ExportSchedule {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(siteId, "siteId must not be null");
        Objects.requireNonNull(dataset, "dataset must not be null");
        Objects.requireNonNull(format, "format must not be null");
        Objects.requireNonNull(frequency, "frequency must not be null");
        Objects.requireNonNull(nextRunAt, "nextRunAt must not be null");
        Objects.requireNonNull(createdAt, "createdAt must not be null");
    }

    /** The schedule in the contract's form. */
    com.openmetrics.api.model.ExportSchedule toApi() {
        return new com.openmetrics.api.model.ExportSchedule(id, siteId, ExportDataset.fromValue(dataset),
                ExportFormat.fromValue(format), environment, ExportFrequency.fromValue(frequency),
                nextRunAt.atOffset(ZoneOffset.UTC), lastExportId, createdAt.atOffset(ZoneOffset.UTC));
    }
}

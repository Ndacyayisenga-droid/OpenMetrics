package com.openmetrics.exports;

import com.openmetrics.api.model.Export;
import com.openmetrics.api.model.ExportDataset;
import com.openmetrics.api.model.ExportFormat;
import com.openmetrics.storage.ObjectStorage;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * An export, as stored in {@code export_jobs}.
 *
 * @param id the export
 * @param organizationId the site's organization
 * @param siteId the site
 * @param requestedBy who asked, or {@code null} once their account is deleted
 * @param dataset {@code events} or {@code sessions}
 * @param format {@code csv} or {@code parquet}
 * @param environment one environment, or {@code null} for all
 * @param from the first local date
 * @param to the last local date
 * @param status {@code queued}, {@code running}, {@code succeeded}, {@code failed}, {@code cancelled} or
 *     {@code expired}
 * @param error {@code too_large} or {@code internal} when failed
 * @param rows rows in the file, once succeeded
 * @param sizeBytes the file's size, once succeeded
 * @param requestedAt when it was created
 * @param finishedAt when it succeeded, failed or was cancelled
 * @param expiresAt when the file is (or was) deleted
 * @param scheduleId the schedule that created it, or {@code null}
 */
record ExportJob(UUID id, UUID organizationId, UUID siteId, @Nullable UUID requestedBy, String dataset, String format,
        @Nullable String environment, LocalDate from, LocalDate to, String status, @Nullable String error,
        @Nullable Long rows, @Nullable Long sizeBytes, Instant requestedAt, @Nullable Instant finishedAt,
        @Nullable Instant expiresAt, @Nullable UUID scheduleId) {

    ExportJob {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(siteId, "siteId must not be null");
        Objects.requireNonNull(dataset, "dataset must not be null");
        Objects.requireNonNull(format, "format must not be null");
        Objects.requireNonNull(from, "from must not be null");
        Objects.requireNonNull(to, "to must not be null");
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(requestedAt, "requestedAt must not be null");
    }

    /** Whether it may still run: queued or running. */
    boolean open() {
        return "queued".equals(status) || "running".equals(status);
    }

    /** Whether its file can be downloaded now. */
    boolean downloadable(final Instant now) {
        return "succeeded".equals(status) && expiresAt != null && expiresAt.isAfter(now);
    }

    /** The file's key: under the site's prefix, so site deletion finds it. */
    String objectKey() {
        return ObjectStorage.sitePrefix(siteId) + "exports/" + id + "." + format;
    }

    /** The name a browser saves the file as. */
    String fileName() {
        return "openmetrics-" + dataset + "-" + from + "-to-" + to + (environment == null ? "" : "-" + environment)
                + "." + format;
    }

    /**
     * The export in the contract's form.
     *
     * @param downloadUrl a fresh link, or {@code null}
     * @param downloadExpiresAt when the link stops working, or {@code null}
     * @return the API object
     */
    Export toApi(final @Nullable URI downloadUrl, final @Nullable Instant downloadExpiresAt) {
        return new Export(id, siteId, ExportDataset.fromValue(dataset), ExportFormat.fromValue(format), environment,
                from, to, Export.StatusEnum.fromValue(status), error == null ? null : Export.ErrorEnum.fromValue(error),
                rows, sizeBytes, utc(requestedAt), utc(finishedAt), utc(expiresAt), downloadUrl, utc(downloadExpiresAt),
                scheduleId);
    }

    private static @Nullable OffsetDateTime utc(final @Nullable Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }
}

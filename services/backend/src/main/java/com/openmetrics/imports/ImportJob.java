package com.openmetrics.imports;

import com.openmetrics.api.model.ImportRowError;
import com.openmetrics.api.model.ImportSource;
import com.openmetrics.api.model.ModelImport;
import com.openmetrics.storage.ObjectStorage;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A row of {@code import_jobs}.
 *
 * @param id the import
 * @param organizationId the site's organization
 * @param siteId the site
 * @param requestedBy who created it, or {@code null} once that account is deleted
 * @param source {@code ga4} or {@code csv}
 * @param environment where the events go
 * @param fileName the file's name, as given
 * @param sizeBytes the file's announced size
 * @param status {@code awaiting_upload}, {@code queued}, {@code running}, {@code succeeded}, {@code failed} or
 *     {@code cancelled}
 * @param error why it failed
 * @param errorDetail a sentence on the error
 * @param rows rows read from the file
 * @param importedRows events added
 * @param rowErrors the first bad rows
 * @param rowErrorCount all bad rows
 * @param firstDate the first local date imported
 * @param lastDate the last local date imported
 * @param createdAt when it was created
 * @param uploadExpiresAt when the upload link stops working
 * @param finishedAt when it ended
 */
record ImportJob(UUID id, UUID organizationId, UUID siteId, @Nullable UUID requestedBy, String source,
        String environment, String fileName, long sizeBytes, String status, @Nullable String error,
        @Nullable String errorDetail, @Nullable Long rows, @Nullable Long importedRows, List<RowError> rowErrors,
        long rowErrorCount, @Nullable LocalDate firstDate, @Nullable LocalDate lastDate, Instant createdAt,
        Instant uploadExpiresAt, @Nullable Instant finishedAt) {

    /** The statuses of imports that have not ended. */
    static final Set<String> OPEN = Set.of("awaiting_upload", "queued", "running");

    /** Checks that no required value is null, and copies the row errors. */
    ImportJob {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        Objects.requireNonNull(siteId, "siteId must not be null");
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(environment, "environment must not be null");
        Objects.requireNonNull(fileName, "fileName must not be null");
        Objects.requireNonNull(status, "status must not be null");
        rowErrors = List.copyOf(rowErrors);
        Objects.requireNonNull(createdAt, "createdAt must not be null");
        Objects.requireNonNull(uploadExpiresAt, "uploadExpiresAt must not be null");
    }

    /**
     * One row that cannot be imported.
     *
     * @param row its number in the file, from 1, without a CSV header
     * @param field the field at fault, or {@code null} for the whole row
     * @param message why, without the value
     */
    record RowError(long row, @Nullable String field, String message) {

        /** Checks that the message is not null. */
        RowError {
            Objects.requireNonNull(message, "message must not be null");
        }
    }

    /** The uploaded file's key: {@code sites/<site id>/imports/<id>}. */
    String objectKey() {
        return ObjectStorage.sitePrefix(siteId) + "imports/" + id;
    }

    /** Whether it awaits its upload, is queued or runs. */
    boolean open() {
        return OPEN.contains(status);
    }

    /** The import as the API shows it, with the upload link while it awaits its upload. */
    ModelImport toApi(final @Nullable URI uploadUrl) {
        return new ModelImport(id, siteId, ImportSource.fromValue(source), environment, fileName, sizeBytes,
                ModelImport.StatusEnum.fromValue(status), error == null ? null : ModelImport.ErrorEnum.fromValue(error),
                errorDetail, rows, importedRows,
                rowErrors.stream().map(error -> new ImportRowError(error.row(), error.field(), error.message())).toList(),
                rowErrorCount, firstDate, lastDate, uploadUrl, uploadUrl == null ? null : utc(uploadExpiresAt),
                Objects.requireNonNull(utc(createdAt)), utc(finishedAt));
    }

    private static @Nullable OffsetDateTime utc(final @Nullable Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }
}

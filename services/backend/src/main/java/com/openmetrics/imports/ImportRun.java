package com.openmetrics.imports;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.audit.Actor;
import com.openmetrics.audit.AuditLog;
import com.openmetrics.audit.Target;
import com.openmetrics.ingest.EventImports;
import com.openmetrics.jobs.Job;
import com.openmetrics.jobs.JobHandler;
import com.openmetrics.jobs.JobQueue;
import com.openmetrics.jobs.JobRequest;
import com.openmetrics.storage.ObjectStorage;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs an {@code import} job (docs/ARCHITECTURE.md P7): reads the uploaded file row by row, maps each row
 * ({@link CsvRows}, {@link Ga4Rows}, then {@link EventImports}), checks its date against the site, and stages the
 * valid rows in ClickHouse. Only when the whole file is read and no row is bad are the staged rows copied into
 * {@code events}; otherwise the import fails with the first {@value #MAX_ROW_ERRORS} bad rows and nothing is added.
 * Either way the staged rows and the uploaded file are removed. Afterwards the rollups of the imported days are built
 * again (the Stats module's {@code rollup-rebuild} job).
 *
 * <p>A row's local date must lie within the site's retention period, not after today, before the first day the site
 * tracked data in the environment, and outside the dates earlier imports added, so that no day is counted twice.
 *
 * <p>A failed attempt is retried by the job runner from the start; the copy into {@code events} removes what an
 * earlier attempt copied. The last failure fails the import with {@code internal} and removes its events.
 *
 * <p>Only an instance with object storage runs imports (without it none can be created), so a worker without it
 * never claims an import job.
 */
@Component
@OnlyInRoles(Role.WORKER)
@ConditionalOnExpression("!'${openmetrics.storage.bucket:}'.isBlank()")
class ImportRun implements JobHandler {

    /** How many bad rows an import keeps. */
    static final int MAX_ROW_ERRORS = 100;

    /** The type of the Stats module's job that builds rollup days again. */
    static final String REBUILD_JOB = "rollup-rebuild";

    /** Attempts of a rebuild: it waits while a rollup job runs. */
    static final int REBUILD_ATTEMPTS = 20;

    private static final Logger LOG = LoggerFactory.getLogger(ImportRun.class);

    private final ImportRepository imports;

    private final ImportStaging staging;

    private final ObjectStorage storage;

    private final JobQueue jobQueue;

    private final AuditLog audit;

    private final ImportsProperties properties;

    private final TransactionTemplate transactions;

    private final Clock clock;

    ImportRun(final ImportRepository imports, final ImportStaging staging, final ObjectStorage storage,
            final JobQueue jobQueue, final AuditLog audit, final ImportsProperties properties,
            final PlatformTransactionManager transactionManager, final Clock clock) {
        this.imports = Objects.requireNonNull(imports, "imports must not be null");
        this.staging = Objects.requireNonNull(staging, "staging must not be null");
        this.storage = Objects.requireNonNull(storage, "storage must not be null");
        this.jobQueue = Objects.requireNonNull(jobQueue, "jobQueue must not be null");
        this.audit = Objects.requireNonNull(audit, "audit must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactionManager,
                "transactionManager must not be null"));
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public String type() {
        return Imports.JOB_TYPE;
    }

    @Override
    public void handle(final Job job) {
        final UUID id = UUID.fromString(job.payload().get("import_id").asString());
        final ImportJob found = imports.find(id).orElse(null);
        if (found == null || !imports.start(id)) {
            LOG.info("Import {} is no longer queued: nothing to do", id);
            return;
        }
        try {
            run(found);
        } catch (final Failure failure) {
            staging.clear(id);
            failed(found, failure.error, failure.getMessage(), failure.rows, failure.rowErrors,
                    failure.rowErrorCount);
            storage.delete(found.objectKey());
            LOG.info("Import {} failed: {}", id, failure.error);
        } catch (final RuntimeException exception) {
            if (job.lastAttempt()) {
                staging.clear(id);
                staging.removeImported(id);
                failed(found, "internal", "The import failed. Nothing was imported; try again later.", null,
                        List.of(), 0);
                storage.delete(found.objectKey());
            }
            throw exception;
        }
    }

    /** Fails a queued or running import and audits it ({@code import.failed}); otherwise leaves it as it is. */
    private void failed(final ImportJob job, final String error, final String detail, final @Nullable Long rows,
            final List<ImportJob.RowError> rowErrors, final long rowErrorCount) {
        transactions.executeWithoutResult(status -> {
            if (imports.fail(job.id(), error, detail, rows, rowErrors, rowErrorCount, clock.instant())) {
                audit.record(Actor.system(), "import.failed", new Target(job.organizationId(), "site", job.siteId()),
                        Map.of("import_id", job.id().toString(), "error", error));
            }
        });
    }

    private void run(final ImportJob job) {
        final UUID id = job.id();
        staging.clear(id);
        final OptionalLong size = storage.size(job.objectKey());
        if (size.isEmpty()) {
            throw new Failure("file_missing", "The uploaded file is gone. Create a new import.");
        }
        if (size.getAsLong() > properties.maxFileBytes()) {
            throw new Failure("too_large", "The file is larger than " + properties.maxFileBytes() + " bytes.");
        }
        final ImportRepository.Site site = imports.site(job.siteId())
                .orElseThrow(() -> new Failure("internal", "The site is being deleted."));
        final ZoneId zone = ZoneId.of(site.timezone());
        final Rows rows = new Rows(job, zone, site.retentionMonths(), LocalDate.now(clock.withZone(zone)),
                staging.firstTrackedDay(job.siteId(), job.environment()),
                imports.imported(job.siteId(), job.environment(), id),
                new EventImports.Target(id, job.siteId(), job.environment(), zone, imports.hostnames(job.siteId()),
                        job.source()));
        final ImportRows.Reader reader = "ga4".equals(job.source()) ? new Ga4Rows() : new CsvRows();
        try (InputStream in = new Limited(storage.open(job.objectKey())
                .orElseThrow(() -> new Failure("file_missing", "The uploaded file is gone. Create a new import.")),
                properties.maxFileBytes())) {
            reader.read(in, rows::accept);
        } catch (final ImportRows.UnreadableFileException exception) {
            throw new Failure("unreadable", exception.getMessage(), rows.read, rows.errors, rows.errorCount);
        } catch (final IOException exception) {
            throw new UncheckedIOException("Import " + id + " could not read its file", exception);
        }
        rows.flush();
        if (rows.errorCount > 0) {
            throw new Failure("invalid_rows", String.format(Locale.ENGLISH,
                    "%,d %s invalid. Nothing was imported.", rows.errorCount, rows.errorCount == 1 ? "row is" : "rows are"),
                    rows.read, rows.errors, rows.errorCount);
        }
        if (rows.first == null || rows.last == null) {
            throw new Failure("unreadable", "The file holds no events to import.", rows.read, List.of(), 0);
        }
        final List<LocalDate> days = staging.stagedDays(id);
        final long imported = staging.merge(id);
        staging.clear(id);
        final LocalDate first = rows.first;
        final LocalDate last = rows.last;
        final long read = rows.read;
        final boolean succeeded = Boolean.TRUE.equals(transactions.execute(status -> {
            if (!imports.succeed(id, read, imported, first, last, clock.instant())) {
                return false;
            }
            audit.record(Actor.system(), "import.succeeded", new Target(job.organizationId(), "site", job.siteId()),
                    Map.of("import_id", id.toString(), "imported_rows", Long.toString(imported)));
            jobQueue.enqueue(JobRequest.of(REBUILD_JOB, Map.of("days", days.stream().map(LocalDate::toString)
                    .toList())).withKey(REBUILD_JOB + ":import:" + id).withMaxAttempts(REBUILD_ATTEMPTS));
            return true;
        }));
        if (!succeeded) {
            staging.removeImported(id);
        }
        storage.delete(job.objectKey());
        LOG.info("Import {} {}: {} rows read, {} events added for {} to {}", id,
                succeeded ? "succeeded" : "was cancelled meanwhile", read, imported, first, last);
    }

    /** Checks and stages the rows as the reader produces them. */
    private final class Rows {

        private final ImportJob job;

        private final ZoneId zone;

        private final int retentionMonths;

        private final LocalDate today;

        private final LocalDate oldest;

        private final @Nullable LocalDate firstTracked;

        private final List<ImportRepository.DateRange> imported;

        private final EventImports.Target target;

        private final List<Object[]> batch = new ArrayList<>();

        private final List<ImportJob.RowError> errors = new ArrayList<>();

        private long read;

        private long errorCount;

        private @Nullable LocalDate first;

        private @Nullable LocalDate last;

        Rows(final ImportJob job, final ZoneId zone, final int retentionMonths, final LocalDate today,
                final @Nullable LocalDate firstTracked, final List<ImportRepository.DateRange> imported,
                final EventImports.Target target) {
            this.job = job;
            this.zone = zone;
            this.retentionMonths = retentionMonths;
            this.today = today;
            this.oldest = today.minusMonths(retentionMonths);
            this.firstTracked = firstTracked;
            this.imported = imported;
            this.target = target;
        }

        void accept(final ImportRows.Parsed parsed) {
            read++;
            if (read > properties.maxRows()) {
                throw new Failure("too_many_rows", "The file has more than " + properties.maxRows() + " rows.",
                        read - 1, errors, errorCount);
            }
            switch (parsed) {
                case ImportRows.Skipped skipped -> {
                }
                case ImportRows.Bad bad -> error(bad.row(), bad.field(), bad.message());
                case ImportRows.Event event -> map(event);
            }
        }

        private void map(final ImportRows.Event event) {
            final EventImports.Result result = EventImports.map(target, event.event());
            if (result instanceof EventImports.Refused(final String field, final String message)) {
                error(event.row(), field, message);
                return;
            }
            final EventImports.Mapped mapped = (EventImports.Mapped) result;
            final String problem = dateProblem(mapped.localDate());
            if (problem != null) {
                error(event.row(), "ga4".equals(job.source()) ? "event_timestamp" : "timestamp", problem);
                return;
            }
            if (errorCount > 0) {
                return;
            }
            first = first == null || mapped.localDate().isBefore(first) ? mapped.localDate() : first;
            last = last == null || mapped.localDate().isAfter(last) ? mapped.localDate() : last;
            batch.add(mapped.values());
            if (batch.size() >= properties.batchRows()) {
                flush();
            }
        }

        private @Nullable String dateProblem(final LocalDate date) {
            if (date.isAfter(today)) {
                return "After today in the site's timezone (" + zone + ").";
            }
            if (date.isBefore(oldest)) {
                return "Before " + oldest + ": older than the site's retention period of " + retentionMonths
                        + " months.";
            }
            if (firstTracked != null && !date.isBefore(firstTracked)) {
                return "On or after " + firstTracked + ", the first day the site tracked data in "
                        + job.environment() + "; importing it would count the day twice.";
            }
            for (final ImportRepository.DateRange range : imported) {
                if (range.contains(date)) {
                    return "Within " + range.from() + " to " + range.to() + ", which an earlier import added.";
                }
            }
            return null;
        }

        private void error(final long row, final @Nullable String field, final String message) {
            errorCount++;
            if (errors.size() < MAX_ROW_ERRORS) {
                errors.add(new ImportJob.RowError(row, field, message));
            }
            batch.clear();
        }

        /** Stages the batch, unless a row was bad: then nothing will be imported, and staging stops. */
        void flush() {
            if (errorCount == 0) {
                staging.stage(batch);
            }
            batch.clear();
        }
    }

    /** Stops reading past the largest file, even if the store holds a larger object than it said. */
    private static final class Limited extends FilterInputStream {

        private final long limit;

        private long count;

        Limited(final InputStream in, final long limit) {
            super(in);
            this.limit = limit;
        }

        @Override
        public int read() throws IOException {
            final int c = super.read();
            if (c != -1) {
                counted(1);
            }
            return c;
        }

        @Override
        public int read(final byte[] buffer, final int offset, final int length) throws IOException {
            final int read = super.read(buffer, offset, length);
            if (read > 0) {
                counted(read);
            }
            return read;
        }

        private void counted(final int bytes) {
            count += bytes;
            if (count > limit) {
                throw new Failure("too_large", "The file is larger than " + limit + " bytes.");
            }
        }
    }

    /** The import fails for a reason the user can act on; nothing is retried. */
    private static final class Failure extends RuntimeException {

        private static final long serialVersionUID = 1L;

        private final String error;

        private final @Nullable Long rows;

        private final transient List<ImportJob.RowError> rowErrors;

        private final long rowErrorCount;

        Failure(final String error, final String detail) {
            this(error, detail, null, List.of(), 0);
        }

        Failure(final String error, final String detail, final @Nullable Long rows,
                final List<ImportJob.RowError> rowErrors, final long rowErrorCount) {
            super(detail);
            this.error = error;
            this.rows = rows;
            this.rowErrors = List.copyOf(rowErrors);
            this.rowErrorCount = rowErrorCount;
        }
    }
}

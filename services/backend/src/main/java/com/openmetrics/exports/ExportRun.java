package com.openmetrics.exports;

import com.openmetrics.ClickHouse;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.audit.Actor;
import com.openmetrics.audit.AuditLog;
import com.openmetrics.audit.Target;
import com.openmetrics.jobs.Job;
import com.openmetrics.jobs.JobHandler;
import com.openmetrics.mail.EmailTemplate;
import com.openmetrics.mail.Language;
import com.openmetrics.mail.Mailer;
import com.openmetrics.storage.ObjectStorage;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs an {@code export} job: counts the rows, has ClickHouse write them to object storage in the export's format
 * ({@code INSERT INTO FUNCTION s3}, streamed, so the backend never holds the data), records the file and emails the
 * requester. An export with more than {@link ExportsProperties#maxRows()} rows fails with {@code too_large}. A failed
 * attempt is retried by the job runner, overwriting the partial file; the last failure fails the export with
 * {@code internal}. An export cancelled while it ran keeps no file. The outcome is audited ({@code export.succeeded} or
 * {@code export.failed}, by the system) in the transaction that records it.
 */
@Component
@OnlyInRoles(Role.WORKER)
class ExportRun implements JobHandler {

    private static final Logger LOG = LoggerFactory.getLogger(ExportRun.class);

    private final ExportRepository exports;

    private final JdbcTemplate clickHouse;

    private final ObjectStorage storage;

    private final Mailer mailer;

    private final ExportsProperties properties;

    private final Clock clock;

    private final AuditLog audit;

    private final TransactionTemplate transactions;

    ExportRun(final ExportRepository exports, @ClickHouse final DataSource clickHouse, final ObjectStorage storage,
            final Mailer mailer, final ExportsProperties properties, final Clock clock, final AuditLog audit,
            final PlatformTransactionManager transactionManager) {
        this.exports = Objects.requireNonNull(exports, "exports must not be null");
        this.clickHouse = new JdbcTemplate(Objects.requireNonNull(clickHouse, "clickHouse must not be null"));
        this.storage = Objects.requireNonNull(storage, "storage must not be null");
        this.mailer = Objects.requireNonNull(mailer, "mailer must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.audit = Objects.requireNonNull(audit, "audit must not be null");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactionManager,
                "transactionManager must not be null"));
    }

    @Override
    public String type() {
        return Exports.JOB_TYPE;
    }

    @Override
    public void handle(final Job job) {
        final UUID id = UUID.fromString(job.payload().get("export_id").asString());
        try {
            run(id);
        } catch (final RuntimeException exception) {
            if (job.lastAttempt()) {
                failed(id, "internal");
            }
            throw exception;
        }
    }

    private void run(final UUID id) {
        final ExportJob export = exports.find(id).orElse(null);
        if (export == null || !exports.start(id)) {
            LOG.info("Export {} is no longer open: nothing to do", id);
            return;
        }
        final long rows = Objects.requireNonNull(clickHouse.queryForObject(ExportQueries.count(export), Long.class));
        if (rows > properties.maxRows()) {
            failed(id, "too_large");
            LOG.info("Export {} has {} rows, more than {}: failed as too large", id, rows, properties.maxRows());
            return;
        }
        final String key = export.objectKey();
        clickHouse.execute(ExportQueries.insert(export, storage.clickHouseTarget(key)));
        final long size = storage.size(key).orElseThrow(
                () -> new IllegalStateException("ClickHouse wrote no file for export " + id));
        final Instant now = clock.instant();
        final boolean succeeded = Boolean.TRUE.equals(transactions.execute(status -> {
            if (!exports.succeed(id, rows, size, now, now.plus(properties.retention()))) {
                return false;
            }
            audit.record(Actor.system(), "export.succeeded", target(export),
                    Map.of("site_id", export.siteId().toString(), "rows", Long.toString(rows)));
            return true;
        }));
        if (!succeeded) {
            storage.delete(key);
            LOG.info("Export {} was cancelled while it ran: its file is deleted", id);
            return;
        }
        LOG.info("Export {} is ready: {} rows, {} bytes", id, rows, size);
        notifyRequester(Objects.requireNonNull(exports.find(id).orElse(null)), now);
    }

    /** Fails an open export and audits it; an export that is no longer open is left as it is. */
    private void failed(final UUID id, final String error) {
        transactions.executeWithoutResult(status -> {
            if (exports.fail(id, error, clock.instant())) {
                exports.find(id).ifPresent(export -> audit.record(Actor.system(), "export.failed", target(export),
                        Map.of("site_id", export.siteId().toString(), "error", error)));
            }
        });
    }

    private static Target target(final ExportJob export) {
        return Target.of(export.organizationId(), "export", export.id());
    }

    private void notifyRequester(final ExportJob export, final Instant now) {
        final Exports.Link link = Exports.link(export, storage, properties, now);
        if (link == null || !mailer.enabled()) {
            return;
        }
        exports.recipient(export).ifPresent(recipient -> {
            final Language language = Language.of(recipient.locale());
            mailer.send(recipient.email(), EmailTemplate.EXPORT_READY, language,
                    Map.of("site_name", recipient.siteName(),
                            "dataset", dataset(export.dataset(), language),
                            "format", export.format().toUpperCase(Locale.ROOT),
                            "period", export.from().equals(export.to()) ? export.from().toString()
                                    : export.from() + language.text(" to ", " bis ") + export.to(),
                            "rows", language.integer(Objects.requireNonNull(export.rows())),
                            "download_url", link.url().toString(),
                            "link_expires", language.time(link.expiresAt().atZone(ZoneOffset.UTC)),
                            "file_expires", language.time(Objects.requireNonNull(export.expiresAt())
                                    .atZone(ZoneOffset.UTC))));
        });
    }

    /** The dataset as the email names it: its API name in English, the web app's German name in German. */
    static String dataset(final String dataset, final Language language) {
        if (language == Language.EN) {
            return dataset;
        }
        return switch (dataset) {
            case "events" -> "die Rohereignisse";
            case "sessions" -> "die Besuche";
            default -> dataset;
        };
    }
}

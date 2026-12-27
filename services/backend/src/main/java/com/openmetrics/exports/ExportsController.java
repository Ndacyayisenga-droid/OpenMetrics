package com.openmetrics.exports;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.PageCursor;
import com.openmetrics.Role;
import com.openmetrics.api.ExportsApi;
import com.openmetrics.api.model.Export;
import com.openmetrics.api.model.ExportCreate;
import com.openmetrics.api.model.ExportPage;
import com.openmetrics.api.model.ExportScheduleCreate;
import com.openmetrics.api.model.ExportScheduleList;
import com.openmetrics.identity.UserProfiles;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/** The Exports endpoints of the contract ({@link ExportsApi}). */
@RestController
@OnlyInRoles(Role.APP)
class ExportsController implements ExportsApi {

    private final UserProfiles userProfiles;

    private final Exports exports;

    private final Clock clock;

    ExportsController(final UserProfiles userProfiles, final Exports exports, final Clock clock) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.exports = Objects.requireNonNull(exports, "exports must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public ResponseEntity<Export> createExport(final UUID siteId, final ExportCreate exportCreate,
            final @Nullable String idempotencyKey) {
        final ExportJob export = exports.create(userProfiles.current().id(), siteId, exportCreate);
        return ResponseEntity.status(HttpStatus.ACCEPTED).location(URI.create("/api/v1/exports/" + export.id()))
                .body(toApi(userProfiles.current().id(), export));
    }

    @Override
    public ResponseEntity<ExportPage> listExports(final UUID siteId, final Integer limit,
            final @Nullable String cursor) {
        final Instant now = clock.instant();
        final UUID afterId = cursor == null ? null : PageCursor.parse(cursor, now).lastId();
        final List<ExportJob> rows = exports.list(userProfiles.current().id(), siteId, afterId, limit + 1);
        final List<ExportJob> page = rows.subList(0, Math.min(limit, rows.size()));
        final String nextCursor = rows.size() > limit ? new PageCursor(page.getLast().id(), now).encode() : null;
        final UUID userId = userProfiles.current().id();
        return ResponseEntity.ok(new ExportPage(page.stream().map(export -> toApi(userId, export)).toList(),
                nextCursor));
    }

    @Override
    public ResponseEntity<Export> getExport(final UUID exportId) {
        final UUID userId = userProfiles.current().id();
        return ResponseEntity.ok(toApi(userId, exports.get(userId, exportId)));
    }

    @Override
    public ResponseEntity<Void> deleteExport(final UUID exportId, final @Nullable String idempotencyKey) {
        exports.delete(userProfiles.current().id(), exportId);
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<com.openmetrics.api.model.ExportSchedule> createExportSchedule(final UUID siteId,
            final ExportScheduleCreate exportScheduleCreate, final @Nullable String idempotencyKey) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(exports.createSchedule(userProfiles.current().id(), siteId, exportScheduleCreate).toApi());
    }

    @Override
    public ResponseEntity<ExportScheduleList> listExportSchedules(final UUID siteId) {
        return ResponseEntity.ok(new ExportScheduleList(exports.listSchedules(userProfiles.current().id(), siteId)
                .stream().map(ExportSchedule::toApi).toList()));
    }

    @Override
    public ResponseEntity<Void> deleteExportSchedule(final UUID exportScheduleId, final @Nullable String idempotencyKey) {
        exports.deleteSchedule(userProfiles.current().id(), exportScheduleId);
        return ResponseEntity.noContent().build();
    }

    private Export toApi(final UUID userId, final ExportJob export) {
        final Exports.Link link = exports.link(userId, export);
        return export.toApi(link == null ? null : link.url(), link == null ? null : link.expiresAt());
    }
}

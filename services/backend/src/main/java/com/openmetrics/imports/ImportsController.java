package com.openmetrics.imports;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.PageCursor;
import com.openmetrics.Role;
import com.openmetrics.api.ImportsApi;
import com.openmetrics.api.model.ImportCreate;
import com.openmetrics.api.model.ImportPage;
import com.openmetrics.api.model.ModelImport;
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

/** The Imports endpoints of the contract ({@link ImportsApi}). */
@RestController
@OnlyInRoles(Role.APP)
class ImportsController implements ImportsApi {

    private final UserProfiles userProfiles;

    private final Imports imports;

    private final Clock clock;

    ImportsController(final UserProfiles userProfiles, final Imports imports, final Clock clock) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.imports = Objects.requireNonNull(imports, "imports must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public ResponseEntity<ModelImport> createImport(final UUID siteId, final ImportCreate importCreate,
            final @Nullable String idempotencyKey) {
        final ImportJob created = imports.create(userProfiles.current().id(), siteId, importCreate);
        return ResponseEntity.status(HttpStatus.CREATED).location(URI.create("/api/v1/imports/" + created.id()))
                .body(toApi(created));
    }

    @Override
    public ResponseEntity<ImportPage> listImports(final UUID siteId, final Integer limit,
            final @Nullable String cursor) {
        final Instant now = clock.instant();
        final UUID afterId = cursor == null ? null : PageCursor.parse(cursor, now).lastId();
        final List<ImportJob> rows = imports.list(userProfiles.current().id(), siteId, afterId, limit + 1);
        final List<ImportJob> page = rows.subList(0, Math.min(limit, rows.size()));
        final String nextCursor = rows.size() > limit ? new PageCursor(page.getLast().id(), now).encode() : null;
        return ResponseEntity.ok(new ImportPage(page.stream().map(this::toApi).toList(), nextCursor));
    }

    @Override
    public ResponseEntity<ModelImport> getImport(final UUID importId) {
        return ResponseEntity.ok(toApi(imports.get(userProfiles.current().id(), importId)));
    }

    @Override
    public ResponseEntity<ModelImport> startImport(final UUID importId, final @Nullable String idempotencyKey) {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(toApi(imports.start(userProfiles.current().id(), importId)));
    }

    @Override
    public ResponseEntity<Void> deleteImport(final UUID importId, final @Nullable String idempotencyKey) {
        imports.delete(userProfiles.current().id(), importId);
        return ResponseEntity.noContent().build();
    }

    private ModelImport toApi(final ImportJob job) {
        return job.toApi(imports.uploadLink(job));
    }
}

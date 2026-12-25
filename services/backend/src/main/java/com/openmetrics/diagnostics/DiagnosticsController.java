package com.openmetrics.diagnostics;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.PageCursor;
import com.openmetrics.Problems;
import com.openmetrics.Role;
import com.openmetrics.api.DiagnosticsApi;
import com.openmetrics.api.model.Diagnostic;
import com.openmetrics.api.model.DiagnosticOutcome;
import com.openmetrics.api.model.DiagnosticPage;
import com.openmetrics.diagnostics.DiagnosticsRepository.StoredDiagnostic;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.sites.SiteAccess;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Diagnostics endpoint of the contract ({@link DiagnosticsApi}): the rejected and warned events of one
 * environment of a site, newest first. A site the user may not read, or an environment it does not have, is
 * {@code 404}.
 */
@RestController
@OnlyInRoles(Role.APP)
class DiagnosticsController implements DiagnosticsApi {

    /** The environment when the request names none. */
    private static final String DEFAULT_ENVIRONMENT = "production";

    private final UserProfiles userProfiles;

    private final SiteAccess siteAccess;

    private final DiagnosticsRepository diagnostics;

    private final Clock clock;

    DiagnosticsController(final UserProfiles userProfiles, final SiteAccess siteAccess,
            final DiagnosticsRepository diagnostics, final Clock clock) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.siteAccess = Objects.requireNonNull(siteAccess, "siteAccess must not be null");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public ResponseEntity<DiagnosticPage> listDiagnostics(final UUID siteId, final @Nullable String environment,
            final @Nullable DiagnosticOutcome outcome, final @Nullable String code, final @Nullable String eventName,
            final Integer limit, final @Nullable String cursor) {
        final ReadableSite site = siteAccess.readable(userProfiles.current().id(), siteId);
        final String name = environment == null ? DEFAULT_ENVIRONMENT : environment;
        if (!DEFAULT_ENVIRONMENT.equals(name) && !siteAccess.hasEnvironment(site, name)) {
            throw new EnvironmentNotFoundException();
        }
        final Instant now = clock.instant();
        final @Nullable UUID afterId = cursor == null ? null : PageCursor.parse(cursor, now).lastId();
        // One more row than limit, to know whether another page follows.
        final List<StoredDiagnostic> rows = diagnostics.list(siteId, new DiagnosticsRepository.Filter(name,
                outcome == null ? null : outcome.getValue(), code, eventName), afterId, limit + 1,
                now.minus(DiagnosticsRepository.RETENTION));
        final List<StoredDiagnostic> page = rows.subList(0, Math.min(limit, rows.size()));
        final @Nullable String nextCursor = rows.size() > limit ? new PageCursor(page.getLast().id(), now).encode()
                : null;
        return ResponseEntity.ok(new DiagnosticPage(page.stream().map(DiagnosticsController::diagnostic).toList(),
                nextCursor));
    }

    @ExceptionHandler(EnvironmentNotFoundException.class)
    ResponseEntity<ProblemDetail> environmentNotFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(HttpStatus.NOT_FOUND, "not_found", "Resource not found",
                        "The site has no environment with this name."));
    }

    private static Diagnostic diagnostic(final StoredDiagnostic row) {
        return new Diagnostic(row.id(), row.receivedAt().atOffset(ZoneOffset.UTC), row.environment(),
                DiagnosticOutcome.fromValue(row.outcome()), row.code(), row.eventIndex(), row.eventId(),
                row.eventName(), row.pointer(), row.detail(), row.payload());
    }

    /** The request names an environment the site does not have. */
    static final class EnvironmentNotFoundException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        EnvironmentNotFoundException() {
            super("The site has no environment with this name.");
        }
    }
}

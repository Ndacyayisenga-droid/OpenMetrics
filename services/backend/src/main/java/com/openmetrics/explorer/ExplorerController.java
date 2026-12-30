package com.openmetrics.explorer;

import com.openmetrics.FieldError;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.api.EventExplorerApi;
import com.openmetrics.api.model.ExplorerEventPage;
import com.openmetrics.explorer.ExplorerRepository.StoredEvent;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Event Explorer endpoint of the contract ({@link EventExplorerApi}): the raw events of one environment of a
 * site received in the last {@link ExplorerRepository#WINDOW} (or a shorter window), newest first, with their
 * filters ({@link ExplorerFilter}).
 */
@RestController
@OnlyInRoles(Role.APP)
class ExplorerController implements EventExplorerApi {

    private final ExplorerSites sites;

    private final ExplorerRepository events;

    private final Clock clock;

    ExplorerController(final ExplorerSites sites, final ExplorerRepository events, final Clock clock) {
        this.sites = Objects.requireNonNull(sites, "sites must not be null");
        this.events = Objects.requireNonNull(events, "events must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public ResponseEntity<ExplorerEventPage> listEvents(final UUID siteId, final @Nullable String environment,
            final @Nullable String eventName, final @Nullable String path, final @Nullable String country,
            final @Nullable String property, final String window, final Integer limit,
            final @Nullable String cursor) {
        final ExplorerSites.Watched watched = sites.resolve(siteId, environment);
        final Instant now = clock.instant();
        final Duration since = window(window);
        final @Nullable ExplorerCursor after = cursor == null ? null : ExplorerCursor.parse(cursor, now);
        // One more row than limit, to know whether another page follows.
        final List<StoredEvent> rows = events.list(watched.siteId(), watched.environment(),
                ExplorerFilter.of(eventName, path, country, property), after, now.minus(since), limit + 1);
        final List<StoredEvent> page = rows.subList(0, Math.min(limit, rows.size()));
        final @Nullable String nextCursor = rows.size() > limit
                ? new ExplorerCursor(page.getLast().receivedAt(), page.getLast().event().eventId(), now).encode()
                : null;
        return ResponseEntity.ok(new ExplorerEventPage(page.stream().map(StoredEvent::event).toList(), nextCursor));
    }

    /** The {@code window} parameter as a duration: 1h, 24h or 7d ({@link ExplorerRepository#WINDOW}). */
    private static Duration window(final String window) {
        return switch (window) {
            case "1h" -> Duration.ofHours(1);
            case "24h" -> Duration.ofHours(24);
            case "7d" -> ExplorerRepository.WINDOW;
            default -> throw new ValidationFailedException(new FieldError("#/query/window", FieldError.INVALID_FORMAT,
                    "The window is 1h, 24h or 7d."));
        };
    }
}

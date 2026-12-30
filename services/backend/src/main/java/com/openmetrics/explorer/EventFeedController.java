package com.openmetrics.explorer;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.api.EventExplorerFeedApi;
import com.openmetrics.api.model.ExplorerEvent;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * The Event Explorer feed of the contract ({@code streamEvents}, tag "Event Explorer feed"): new events of one
 * environment of a site as server-sent events. Mapped here rather than through the generated
 * {@link EventExplorerFeedApi}, whose signature cannot return a stream; the parameters carry the same constraints.
 */
@RestController
@OnlyInRoles(Role.APP)
class EventFeedController {

    /** Asks proxies such as nginx not to buffer the stream. */
    private static final String NO_BUFFERING = "X-Accel-Buffering";

    private final ExplorerSites sites;

    private final EventFeed feed;

    private final ExplorerProperties properties;

    EventFeedController(final ExplorerSites sites, final EventFeed feed, final ExplorerProperties properties) {
        this.sites = Objects.requireNonNull(sites, "sites must not be null");
        this.feed = Objects.requireNonNull(feed, "feed must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
    }

    @GetMapping(value = EventExplorerFeedApi.PATH_STREAM_EVENTS,
            produces = {MediaType.TEXT_EVENT_STREAM_VALUE, MediaType.APPLICATION_PROBLEM_JSON_VALUE})
    ResponseEntity<SseEmitter> streamEvents(@PathVariable("site_id") final UUID siteId,
            @Pattern(regexp = "^[a-z][a-z0-9_-]{0,31}$")
            @RequestParam(value = "environment", required = false) final @Nullable String environment,
            @Pattern(regexp = "^[A-Za-z0-9_.:-]+$") @Size(min = 1, max = 120)
            @RequestParam(value = "event_name", required = false) final @Nullable String eventName,
            @Size(min = 1, max = 2048) @RequestParam(value = "path", required = false) final @Nullable String path,
            @Pattern(regexp = "^[A-Z]{2}$")
            @RequestParam(value = "country", required = false) final @Nullable String country,
            @Pattern(regexp = "^[^:]{1,255}:.+$") @Size(min = 3, max = 512)
            @RequestParam(value = "property", required = false) final @Nullable String property)
            throws IOException {
        final ExplorerSites.Watched watched = sites.resolve(siteId, environment);
        final ExplorerFilter filter = ExplorerFilter.of(eventName, path, country, property);
        final SseEmitter emitter = new SseEmitter(properties.streamTimeout().toMillis());
        final Runnable unsubscribe = feed.subscribe(watched, filter, new EmitterSink(emitter));
        emitter.onCompletion(unsubscribe);
        emitter.onTimeout(() -> {
            unsubscribe.run();
            emitter.complete();
        });
        emitter.onError(error -> unsubscribe.run());
        try {
            emitter.send(SseEmitter.event().comment("connected"));
        } catch (final IOException | IllegalStateException exception) {
            unsubscribe.run();
            throw exception;
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(NO_BUFFERING, "no")
                .contentType(MediaType.TEXT_EVENT_STREAM)
                .body(emitter);
    }

    /** Sends the feed's messages as server-sent events. */
    private record EmitterSink(SseEmitter emitter) implements EventFeed.Sink {

        @Override
        public void event(final ExplorerEvent event) throws IOException {
            emitter.send(SseEmitter.event().name("event").id(event.eventId().toString())
                    .data(event, MediaType.APPLICATION_JSON));
        }

        @Override
        public void comment(final String text) throws IOException {
            emitter.send(SseEmitter.event().comment(text));
        }

        @Override
        public void close() {
            emitter.complete();
        }
    }
}

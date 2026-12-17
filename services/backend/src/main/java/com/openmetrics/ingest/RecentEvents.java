package com.openmetrics.ingest;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * The events this instance stored recently (docs/ARCHITECTURE.md section 7.4): the {@code event_id}s of the last
 * {@value #WINDOW_MINUTES} minutes per environment, so a retry of a stored event is acknowledged without being
 * stored again. This catches the usual retry on one instance, not two copies sent at once, retries after a restart or
 * retries that reach another instance; queries count distinct {@code event_id}s for those. At most
 * {@value #MAX_ENTRIES} ids are kept; under more traffic the oldest go first and the window is shorter.
 *
 * <p>Stored events are counted per site in the metric {@value #METRIC} (tag {@code site}), which usage
 * reconciliation compares with ClickHouse. Retries acknowledged from this window are not counted again.
 */
@Component
class RecentEvents {

    /** Stored events per site. */
    static final String METRIC = "openmetrics.ingest.events.accepted";

    static final int WINDOW_MINUTES = 15;

    static final int MAX_ENTRIES = 250_000;

    /** An event id is unique within its environment only: another site cannot mark ids as seen for this one. */
    private record Key(UUID environmentId, UUID eventId) {
    }

    private final Cache<Key, Boolean> stored;

    private final MeterRegistry meters;

    @Autowired
    RecentEvents(final MeterRegistry meters) {
        this(meters, Ticker.systemTicker());
    }

    RecentEvents(final MeterRegistry meters, final Ticker ticker) {
        this.meters = Objects.requireNonNull(meters, "meters must not be null");
        this.stored = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofMinutes(WINDOW_MINUTES))
                .maximumSize(MAX_ENTRIES)
                .ticker(Objects.requireNonNull(ticker, "ticker must not be null"))
                .build();
    }

    /**
     * The events still to store: those not stored within the window, each id once.
     *
     * @param source the environment of the events
     * @param events the accepted events of a request
     * @return the events to store, in order
     */
    List<ValidatedEvent> unseen(final EventSource source, final List<ValidatedEvent> events) {
        Objects.requireNonNull(source, "source must not be null");
        final Set<UUID> ids = new HashSet<>();
        final List<ValidatedEvent> unseen = new ArrayList<>(events.size());
        for (final ValidatedEvent event : events) {
            if (ids.add(event.eventId())
                    && stored.getIfPresent(new Key(source.environmentId(), event.eventId())) == null) {
                unseen.add(event);
            }
        }
        return unseen;
    }

    /**
     * Remembers stored events and counts them.
     *
     * @param source the environment of the events
     * @param events the events the writer stored
     */
    void stored(final EventSource source, final List<ValidatedEvent> events) {
        Objects.requireNonNull(source, "source must not be null");
        events.forEach(event -> stored.put(new Key(source.environmentId(), event.eventId()), Boolean.TRUE));
        Counter.builder(METRIC).tag("site", source.siteId().toString()).register(meters).increment(events.size());
    }
}

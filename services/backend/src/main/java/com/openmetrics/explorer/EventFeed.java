package com.openmetrics.explorer;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.api.model.ExplorerEvent;
import com.openmetrics.explorer.ExplorerRepository.StoredEvent;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/**
 * The live Explorer feed: streams subscribe to a site and environment, and one poll per watched site and environment
 * asks ClickHouse every {@link ExplorerProperties#pollInterval()} for the events received since the last poll, then
 * sends each new event to the streams that watch it (docs/ARCHITECTURE.md feature D1; Valkey or Redpanda may replace
 * the polling later, open question 13).
 *
 * <p>Each poll looks {@link ExplorerProperties#overlap()} further back than the newest event it has seen, because a
 * slower ingest request can store an event with an earlier receive time after a faster one; events already sent are
 * recognized by their ID. A poll reads at most {@link #POLL_LIMIT} events; when it gets that many, the next one does
 * not look back, so a busy site cannot hold the feed in its overlap. Only events received after a site and
 * environment started being watched are sent.
 *
 * <p>Streams count against {@link ExplorerProperties#streamsPerUser()} and {@link ExplorerProperties#maxStreams()},
 * end after {@link ExplorerProperties#streamTimeout()} (the controller's emitter), and are closed when the
 * application stops, before the web server's graceful shutdown waits for open requests.
 */
@Component
@OnlyInRoles(Role.APP)
class EventFeed implements SmartLifecycle {

    /** The most events one poll reads for one site and environment. */
    static final int POLL_LIMIT = 1000;

    private static final Logger LOG = LoggerFactory.getLogger(EventFeed.class);

    private final ExplorerRepository events;

    private final ExplorerProperties properties;

    private final Clock clock;

    /** Guards {@link #watches}, {@link #streamsPerUser} and the subscriber lists' membership. */
    private final Object lock = new Object();

    private final Map<Key, Watch> watches = new HashMap<>();

    private final Map<UUID, Integer> streamsPerUser = new HashMap<>();

    private @Nullable ScheduledExecutorService executor;

    private volatile boolean running;

    EventFeed(final ExplorerRepository events, final ExplorerProperties properties, final Clock clock) {
        this.events = Objects.requireNonNull(events, "events must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Where a stream's messages go: the controller's server-sent events emitter.
     */
    interface Sink {

        /**
         * Sends an event.
         *
         * @param event the event
         * @throws IOException if the client is gone
         */
        void event(ExplorerEvent event) throws IOException;

        /**
         * Sends a comment line, which clients ignore.
         *
         * @param text the comment
         * @throws IOException if the client is gone
         */
        void comment(String text) throws IOException;

        /** Ends the stream. */
        void close();
    }

    /** A watched site and environment. */
    private record Key(UUID siteId, String environment) {
    }

    /** One stream. */
    private record Subscriber(UUID userId, ExplorerFilter filter, Sink sink) {
    }

    /** The poll state of a watched site and environment; read and changed by the poll thread only. */
    private static final class Watch {

        private final Instant start;

        private final List<Subscriber> subscribers = new CopyOnWriteArrayList<>();

        /** IDs of the events sent recently, with their receive times, so the overlap sends none twice. */
        private final Map<UUID, Instant> recent = new LinkedHashMap<>();

        private Instant watermark;

        private Instant lastMessage;

        private boolean behind;

        private Watch(final Instant start) {
            this.start = start;
            this.watermark = start;
            this.lastMessage = start;
        }
    }

    /**
     * Starts a stream of the new events of a site and environment that match the filters.
     *
     * @param watched the user, site and environment
     * @param filter the filters the events must match
     * @param sink where the events go
     * @return a handle that ends the subscription; call it when the stream ends
     * @throws TooManyStreamsException if the user or this process has the most streams open
     */
    Runnable subscribe(final ExplorerSites.Watched watched, final ExplorerFilter filter, final Sink sink) {
        Objects.requireNonNull(watched, "watched must not be null");
        Objects.requireNonNull(filter, "filter must not be null");
        Objects.requireNonNull(sink, "sink must not be null");
        final Key key = new Key(watched.siteId(), watched.environment());
        final Subscriber subscriber = new Subscriber(watched.userId(), filter, sink);
        synchronized (lock) {
            if (!running || streams() >= properties.maxStreams()) {
                throw new TooManyStreamsException(false);
            }
            if (streamsPerUser.getOrDefault(watched.userId(), 0) >= properties.streamsPerUser()) {
                throw new TooManyStreamsException(true);
            }
            streamsPerUser.merge(watched.userId(), 1, Integer::sum);
            watches.computeIfAbsent(key, ignored -> new Watch(clock.instant())).subscribers.add(subscriber);
        }
        return () -> unsubscribe(key, subscriber);
    }

    private void unsubscribe(final Key key, final Subscriber subscriber) {
        synchronized (lock) {
            final @Nullable Watch watch = watches.get(key);
            if (watch == null || !watch.subscribers.remove(subscriber)) {
                return;
            }
            streamsPerUser.computeIfPresent(subscriber.userId(), (ignored, count) -> count <= 1 ? null : count - 1);
            if (watch.subscribers.isEmpty()) {
                watches.remove(key);
            }
        }
    }

    /** Streams open in this process. */
    int streams() {
        synchronized (lock) {
            return watches.values().stream().mapToInt(watch -> watch.subscribers.size()).sum();
        }
    }

    /** Sites and environments watched in this process. */
    int watched() {
        synchronized (lock) {
            return watches.size();
        }
    }

    /** Asks for the new events of every watched site and environment and sends them; runs on the poll thread. */
    void poll() {
        final List<Map.Entry<Key, Watch>> snapshot;
        synchronized (lock) {
            snapshot = new ArrayList<>(watches.entrySet());
        }
        for (final Map.Entry<Key, Watch> entry : snapshot) {
            try {
                poll(entry.getKey(), entry.getValue());
            } catch (final RuntimeException exception) {
                // A failed query (ClickHouse unavailable) is retried with the next poll; the streams stay open.
                LOG.warn("Explorer feed could not poll new events", exception);
            }
        }
    }

    private void poll(final Key key, final Watch watch) {
        final Instant from = watch.behind ? watch.watermark : watch.watermark.minus(properties.overlap());
        final List<StoredEvent> found = events.receivedAfter(key.siteId(), key.environment(),
                from.isBefore(watch.start) ? watch.start : from, POLL_LIMIT);
        watch.behind = found.size() >= POLL_LIMIT;
        final Instant now = clock.instant();
        for (final StoredEvent stored : found) {
            final ExplorerEvent event = stored.event();
            if (watch.recent.putIfAbsent(event.eventId(), stored.receivedAt()) != null) {
                continue;
            }
            if (stored.receivedAt().isAfter(watch.watermark)) {
                watch.watermark = stored.receivedAt();
            }
            for (final Subscriber subscriber : watch.subscribers) {
                if (subscriber.filter().matches(event)) {
                    send(key, subscriber, sink -> sink.event(event));
                }
            }
            watch.lastMessage = now;
        }
        final Instant forget = watch.watermark.minus(properties.overlap()).minus(properties.overlap());
        for (final Iterator<Instant> received = watch.recent.values().iterator(); received.hasNext(); ) {
            if (received.next().isBefore(forget)) {
                received.remove();
            }
        }
        if (!now.isBefore(watch.lastMessage.plus(properties.heartbeatInterval()))) {
            for (final Subscriber subscriber : watch.subscribers) {
                send(key, subscriber, sink -> sink.comment("heartbeat"));
            }
            watch.lastMessage = now;
        }
    }

    /** A message to a stream. */
    @FunctionalInterface
    private interface Message {
        void sendTo(Sink sink) throws IOException;
    }

    private void send(final Key key, final Subscriber subscriber, final Message message) {
        try {
            message.sendTo(subscriber.sink());
        } catch (final IOException | IllegalStateException exception) {
            // The client went away, or the stream already ended.
            unsubscribe(key, subscriber);
            subscriber.sink().close();
        }
    }

    @Override
    public void start() {
        final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            final Thread thread = new Thread(runnable, "explorer-feed");
            thread.setDaemon(true);
            return thread;
        });
        final long interval = properties.pollInterval().toMillis();
        scheduler.scheduleWithFixedDelay(this::poll, interval, interval, TimeUnit.MILLISECONDS);
        executor = scheduler;
        running = true;
    }

    /** Closes every stream, so the web server's graceful shutdown does not wait for them. */
    @Override
    public void stop() {
        running = false;
        final @Nullable ScheduledExecutorService scheduler = executor;
        if (scheduler != null) {
            scheduler.shutdownNow();
        }
        final List<Subscriber> open = new ArrayList<>();
        synchronized (lock) {
            watches.values().forEach(watch -> open.addAll(watch.subscribers));
            watches.clear();
            streamsPerUser.clear();
        }
        open.forEach(subscriber -> subscriber.sink().close());
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    /** The user, or this process, has the most streams open. */
    static final class TooManyStreamsException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        private final boolean perUser;

        TooManyStreamsException(final boolean perUser) {
            super(perUser ? "The user has the most streams open." : "The process has the most streams open.");
            this.perUser = perUser;
        }

        /** Whether the user's limit, rather than the process's, was reached. */
        boolean perUser() {
            return perUser;
        }
    }
}

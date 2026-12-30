package com.openmetrics.explorer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.openmetrics.MutableClock;
import com.openmetrics.api.model.ExplorerEvent;
import com.openmetrics.api.model.ExplorerEventUtm;
import com.openmetrics.api.model.ExplorerUrlPart;
import com.openmetrics.explorer.ExplorerRepository.StoredEvent;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.IntStream;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class EventFeedTests {

    private static final Instant START = Instant.parse("2026-12-25T10:00:00Z");

    private static final UUID SITE = UUID.randomUUID();

    private static final UUID USER = UUID.randomUUID();

    private final MutableClock clock = new MutableClock(START);

    private final StubRepository repository = new StubRepository();

    private EventFeed feed;

    @BeforeEach
    void startFeed() {
        // Polls an hour apart: the tests poll by hand. The heartbeat cannot come more often than the polls.
        feed = new EventFeed(repository, new ExplorerProperties(Duration.ofHours(1), Duration.ofSeconds(5),
                Duration.ofHours(1), Duration.ofMinutes(10), 2, 3), clock);
        feed.start();
    }

    @AfterEach
    void stopFeed() {
        feed.stop();
    }

    @Nested
    class Delivery {

        @Test
        void sendsNewEventsOnceAlthoughPollsOverlap() {
            //GIVEN
            final RecordingSink sink = new RecordingSink();
            feed.subscribe(watched(USER, "production"), ExplorerFilter.NONE, sink);
            final StoredEvent first = stored("pageview", START.plusMillis(500));
            repository.events.add(first);
            //WHEN
            feed.poll();
            final StoredEvent second = stored("signup", START.plusMillis(800));
            repository.events.add(second);
            feed.poll();
            //THEN
            assertThat(sink.events).as("each event exactly once")
                    .containsExactly(first.event().eventId(), second.event().eventId());
        }

        @Test
        void looksBackByTheOverlapButNotBeforeWatchingStarted() {
            //GIVEN
            feed.subscribe(watched(USER, "production"), ExplorerFilter.NONE, new RecordingSink());
            //WHEN
            feed.poll();
            clock.set(START.plusSeconds(60));
            repository.events.add(stored("pageview", START.plusSeconds(59)));
            feed.poll();
            feed.poll();
            //THEN
            assertThat(repository.afters).as("first from the start, then the newest event minus the overlap")
                    .containsExactly(START, START, START.plusSeconds(54));
        }

        @Test
        void sendsEventsStoredLateWithinTheOverlap() {
            //GIVEN
            final RecordingSink sink = new RecordingSink();
            feed.subscribe(watched(USER, "production"), ExplorerFilter.NONE, sink);
            repository.events.add(stored("pageview", START.plusSeconds(10)));
            feed.poll();
            //WHEN an event received earlier is stored after the poll
            final StoredEvent late = stored("pageview", START.plusSeconds(8));
            repository.events.add(late);
            feed.poll();
            //THEN
            assertThat(sink.events).as("late event sent").hasSize(2).contains(late.event().eventId());
        }

        @Test
        void doesNotLookBackAfterAFullPoll() {
            //GIVEN
            feed.subscribe(watched(USER, "production"), ExplorerFilter.NONE, new RecordingSink());
            IntStream.range(0, EventFeed.POLL_LIMIT).forEach(index ->
                    repository.events.add(stored("pageview", START.plusMillis(index + 1))));
            //WHEN
            feed.poll();
            feed.poll();
            //THEN
            assertThat(repository.afters.get(1)).as("next poll starts at the newest event")
                    .isEqualTo(START.plusMillis(EventFeed.POLL_LIMIT));
            assertThat(repository.limits).containsOnly(EventFeed.POLL_LIMIT);
        }

        @Test
        void filtersByEventName() {
            //GIVEN
            final RecordingSink signups = new RecordingSink();
            final RecordingSink all = new RecordingSink();
            feed.subscribe(watched(USER, "production"), new ExplorerFilter("signup", null, null, null, null), signups);
            feed.subscribe(watched(UUID.randomUUID(), "production"), ExplorerFilter.NONE, all);
            final StoredEvent signup = stored("signup", START.plusMillis(1));
            repository.events.add(stored("pageview", START.plusMillis(2)));
            repository.events.add(signup);
            //WHEN
            feed.poll();
            //THEN
            assertThat(signups.events).containsExactly(signup.event().eventId());
            assertThat(all.events).hasSize(2);
            assertThat(feed.watched()).as("one poll for both streams").isEqualTo(1);
        }

        @Test
        void asksForTheWatchedSiteAndEnvironment() {
            //GIVEN
            feed.subscribe(watched(USER, "staging"), ExplorerFilter.NONE, new RecordingSink());
            //WHEN
            feed.poll();
            //THEN
            assertThat(repository.queries).containsExactly(SITE + "/staging");
        }

        @Test
        void keepsStreamsOpenWhenAPollFails() {
            //GIVEN
            final RecordingSink sink = new RecordingSink();
            feed.subscribe(watched(USER, "production"), ExplorerFilter.NONE, sink);
            repository.failing = true;
            //WHEN
            feed.poll();
            //THEN
            assertThat(sink.closed).isFalse();
            assertThat(feed.streams()).isEqualTo(1);
        }
    }

    @Nested
    class Heartbeat {

        @Test
        void sendsAHeartbeatToIdleStreams() {
            //GIVEN
            final RecordingSink sink = new RecordingSink();
            feed.subscribe(watched(USER, "production"), ExplorerFilter.NONE, sink);
            //WHEN
            clock.set(START.plusSeconds(3599));
            feed.poll();
            final int before = sink.comments.size();
            clock.set(START.plusSeconds(3600));
            feed.poll();
            //THEN
            assertThat(before).as("no heartbeat before the interval").isZero();
            assertThat(sink.comments).containsExactly("heartbeat");
        }

        @Test
        void eventsPostponeTheHeartbeat() {
            //GIVEN
            final RecordingSink sink = new RecordingSink();
            feed.subscribe(watched(USER, "production"), new ExplorerFilter("signup", null, null, null, null), sink);
            clock.set(START.plusSeconds(10));
            repository.events.add(stored("pageview", START.plusSeconds(9)));
            feed.poll();
            //WHEN
            clock.set(START.plusSeconds(3600));
            feed.poll();
            //THEN
            assertThat(sink.comments).as("an event under an hour ago, even one filtered out, keeps the stream busy").isEmpty();
        }
    }

    @Nested
    class Limits {

        @Test
        void refusesMoreStreamsThanAUserMayOpen() {
            //GIVEN
            feed.subscribe(watched(USER, "production"), ExplorerFilter.NONE, new RecordingSink());
            feed.subscribe(watched(USER, "staging"), ExplorerFilter.NONE, new RecordingSink());
            //WHEN / THEN
            assertThatThrownBy(() -> feed.subscribe(watched(USER, "production"), ExplorerFilter.NONE, new RecordingSink()))
                    .isInstanceOfSatisfying(EventFeed.TooManyStreamsException.class,
                            exception -> assertThat(exception.perUser()).isTrue());
        }

        @Test
        void refusesMoreStreamsThanTheProcessKeeps() {
            //GIVEN
            feed.subscribe(watched(UUID.randomUUID(), "production"), ExplorerFilter.NONE, new RecordingSink());
            feed.subscribe(watched(UUID.randomUUID(), "production"), ExplorerFilter.NONE, new RecordingSink());
            feed.subscribe(watched(UUID.randomUUID(), "production"), ExplorerFilter.NONE, new RecordingSink());
            //WHEN / THEN
            assertThatThrownBy(() -> feed.subscribe(watched(USER, "production"), ExplorerFilter.NONE, new RecordingSink()))
                    .isInstanceOfSatisfying(EventFeed.TooManyStreamsException.class,
                            exception -> assertThat(exception.perUser()).isFalse());
        }

        @Test
        void unsubscribingFreesTheStreamOnce() {
            //GIVEN
            final Runnable first = feed.subscribe(watched(USER, "production"), ExplorerFilter.NONE, new RecordingSink());
            feed.subscribe(watched(USER, "production"), ExplorerFilter.NONE, new RecordingSink());
            //WHEN
            first.run();
            first.run();
            //THEN
            assertThat(feed.streams()).isEqualTo(1);
            feed.subscribe(watched(USER, "production"), ExplorerFilter.NONE, new RecordingSink());
            assertThatThrownBy(() -> feed.subscribe(watched(USER, "production"), ExplorerFilter.NONE, new RecordingSink()))
                    .as("running the handle twice frees only one stream")
                    .isInstanceOf(EventFeed.TooManyStreamsException.class);
        }

        @Test
        void stopsWatchingWhenTheLastStreamEnds() {
            //GIVEN
            final Runnable unsubscribe = feed.subscribe(watched(USER, "production"), ExplorerFilter.NONE, new RecordingSink());
            //WHEN
            unsubscribe.run();
            feed.poll();
            //THEN
            assertThat(feed.watched()).isZero();
            assertThat(repository.queries).as("nothing watched, nothing asked").isEmpty();
        }

        @Test
        void dropsStreamsWhoseClientIsGone() {
            //GIVEN
            final RecordingSink gone = new RecordingSink();
            gone.failing = true;
            final RecordingSink open = new RecordingSink();
            feed.subscribe(watched(USER, "production"), ExplorerFilter.NONE, gone);
            feed.subscribe(watched(UUID.randomUUID(), "production"), ExplorerFilter.NONE, open);
            repository.events.add(stored("pageview", START.plusMillis(1)));
            //WHEN
            feed.poll();
            //THEN
            assertThat(gone.closed).isTrue();
            assertThat(open.events).hasSize(1);
            assertThat(feed.streams()).isEqualTo(1);
            feed.subscribe(watched(USER, "production"), ExplorerFilter.NONE, new RecordingSink());
            feed.subscribe(watched(USER, "production"), ExplorerFilter.NONE, new RecordingSink());
        }

        @Test
        void stoppingClosesEveryStreamAndRefusesNewOnes() {
            //GIVEN
            final RecordingSink sink = new RecordingSink();
            feed.subscribe(watched(USER, "production"), ExplorerFilter.NONE, sink);
            //WHEN
            feed.stop();
            //THEN
            assertThat(sink.closed).isTrue();
            assertThat(feed.streams()).isZero();
            assertThat(feed.isRunning()).isFalse();
            assertThatThrownBy(() -> feed.subscribe(watched(USER, "production"), ExplorerFilter.NONE, new RecordingSink()))
                    .isInstanceOf(EventFeed.TooManyStreamsException.class);
        }
    }

    private static ExplorerSites.Watched watched(final UUID userId, final String environment) {
        return new ExplorerSites.Watched(userId, SITE, environment);
    }

    private static StoredEvent stored(final String name, final Instant receivedAt) {
        final ExplorerEvent event = new ExplorerEvent(UUID.randomUUID(), name, "production",
                receivedAt.atOffset(ZoneOffset.UTC), receivedAt.atOffset(ZoneOffset.UTC),
                new ExplorerUrlPart("example.com", "/"), new ExplorerUrlPart(null, null), "direct",
                new ExplorerEventUtm(null, null, null, null, null), null, null, null, "Firefox", "120", "Linux", null,
                "desktop", false, Map.of(), null, null, ExplorerEvent.ValidationStatusEnum.UNVALIDATED);
        return new StoredEvent(event, receivedAt);
    }

    /** Answers from a list of stored events, like ClickHouse would, and records what it was asked. */
    private static final class StubRepository extends ExplorerRepository {

        private final List<StoredEvent> events = new CopyOnWriteArrayList<>();

        private final List<Instant> afters = new ArrayList<>();

        private final List<Integer> limits = new ArrayList<>();

        private final List<String> queries = new ArrayList<>();

        private boolean failing;

        private StubRepository() {
            super(mock(DataSource.class));
        }

        @Override
        List<StoredEvent> receivedAfter(final UUID siteId, final String environment, final Instant after,
                final int limit) {
            afters.add(after);
            limits.add(limit);
            queries.add(siteId + "/" + environment);
            if (failing) {
                throw new IllegalStateException("ClickHouse is unavailable");
            }
            return events.stream()
                    .filter(stored -> stored.receivedAt().isAfter(after))
                    .sorted((left, right) -> left.receivedAt().compareTo(right.receivedAt()))
                    .limit(limit)
                    .toList();
        }
    }

    private static final class RecordingSink implements EventFeed.Sink {

        private final List<UUID> events = new ArrayList<>();

        private final List<String> comments = new ArrayList<>();

        private boolean failing;

        private boolean closed;

        @Override
        public void event(final ExplorerEvent event) throws IOException {
            if (failing) {
                throw new IOException("Broken pipe");
            }
            events.add(event.eventId());
        }

        @Override
        public void comment(final String text) throws IOException {
            if (failing) {
                throw new IOException("Broken pipe");
            }
            comments.add(text);
        }

        @Override
        public void close() {
            closed = true;
        }
    }
}

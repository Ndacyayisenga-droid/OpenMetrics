package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.sites.trackingkeys.ResolvedTrackingKey;
import com.openmetrics.sites.trackingkeys.Exclusions;
import com.openmetrics.sites.trackingkeys.LocationPrecision;
import com.openmetrics.sites.trackingkeys.PersonalDataGuard;
import com.openmetrics.sites.trackingkeys.ValidationMode;
import java.lang.reflect.RecordComponent;
import java.net.InetAddress;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** {@link EventEnricher}: the steps together, and the local date in the site's timezone. */
class EventEnricherTests {

    private static final Locations COUNTRIES = new Locations(LocationsTests.DATABASE);

    private static final EventEnricher ENRICHER = new EventEnricher(UserAgentsTests.USER_AGENTS, COUNTRIES,
            VisitorIdsTests.visitorIds());

    private static final String FIREFOX = "Mozilla/5.0 (X11; Linux x86_64; rv:133.0) Gecko/20100101 Firefox/133.0";

    @AfterAll
    static void close() throws Exception {
        COUNTRIES.close();
    }

    private static ResolvedTrackingKey site(final String timezone) {
        return new ResolvedTrackingKey(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "production",
                Set.of("shop.example.com"), timezone, ValidationMode.OFF, PersonalDataGuard.WARN);
    }

    private static ValidatedEvent event(final String name, final String url, final String referrer,
            final Instant receivedAt) {
        return new ValidatedEvent(UUID.fromString("0193b9e2-6c1d-7c4a-9f2e-000000000001"), name, url, referrer,
                receivedAt, receivedAt, null, null,
                ValidatedEvent.Properties.NONE, false);
    }

    @Test
    void shouldStoreTheLocationOnlyAsPreciselyAsTheSiteWants() throws Exception {
        // GIVEN a city database, and sites that store the country only, or country and region
        try (Locations cities = new Locations(LocationsTests.CITY_DATABASE)) {
            final EventEnricher enricher = new EventEnricher(UserAgentsTests.USER_AGENTS, cities,
                    VisitorIdsTests.visitorIds());
            final Instant received = Instant.parse("2026-12-17T10:15:30Z");
            final List<ValidatedEvent> events = List.of(event("pageview", "https://shop.example.com/", null, received));
            final ValidatedEvent server = new ValidatedEvent(UUID.fromString("0193b9e2-6c1d-7c4a-9f2e-000000000002"),
                    "order_completed", null, null, received, received, null, null, ValidatedEvent.Properties.NONE,
                    false, false, new ValidatedEvent.Context(InetAddress.ofLiteral("81.2.69.142"), FIREFOX));

            // WHEN
            final Locations.Location country = enricher.enrich(site(LocationPrecision.COUNTRY),
                    InetAddress.ofLiteral("81.2.69.142"), FIREFOX, events).getFirst().location();
            final Locations.Location region = enricher.enrich(site(LocationPrecision.REGION),
                    InetAddress.ofLiteral("81.2.69.142"), FIREFOX, events).getFirst().location();
            final Locations.Location city = enricher.enrich(site(LocationPrecision.CITY),
                    InetAddress.ofLiteral("81.2.69.142"), FIREFOX, events).getFirst().location();
            final Locations.Location serverCountry = enricher.enrichServer(site(LocationPrecision.COUNTRY),
                    InetAddress.ofLiteral("198.51.100.1"), List.of(server)).getFirst().location();

            // THEN
            assertThat(country).as("country only").isEqualTo(new Locations.Location("GB", "", ""));
            assertThat(region).as("country and region").isEqualTo(new Locations.Location("GB", "England", ""));
            assertThat(city).as("down to the city").isEqualTo(new Locations.Location("GB", "England", "London"));
            assertThat(serverCountry).as("server event, country only").isEqualTo(new Locations.Location("GB", "", ""));
        }
    }

    private static ResolvedTrackingKey site(final LocationPrecision precision) {
        return new ResolvedTrackingKey(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "production",
                Set.of("shop.example.com"), "UTC", ValidationMode.OFF, PersonalDataGuard.WARN,
                Exclusions.NONE.matcher(), false, precision);
    }

    @Test
    void shouldEnrichEveryEventOfARequest() {
        // GIVEN
        final Instant received = Instant.parse("2026-12-17T10:15:30Z");
        final List<ValidatedEvent> events = List.of(
                event("pageview", "https://shop.example.com/pricing?utm_source=newsletter&utm_medium=email&id=7",
                        "https://mail.google.com/mail/u/0/", received),
                event("signup", null, null, received));

        // WHEN
        final List<EnrichedEvent> enriched = ENRICHER.enrich(site("Europe/Berlin"),
                InetAddress.ofLiteral("81.2.69.142"), FIREFOX, events);

        // THEN
        assertThat(enriched).hasSize(2);
        final EnrichedEvent pageview = enriched.getFirst();
        assertThat(pageview.event()).as("event").isSameAs(events.getFirst());
        assertThat(pageview.page()).as("page").isEqualTo(new PageUrls.Page("shop.example.com", "/pricing",
                new PageUrls.Utm("newsletter", "email", "", "", "")));
        assertThat(pageview.referrer()).as("referrer")
                .isEqualTo(new PageUrls.Referrer("mail.google.com", "/mail/u/0/"));
        assertThat(pageview.channel()).as("channel").isEqualTo("email");
        assertThat(pageview.location().countryCode()).as("country").isEqualTo("GB");
        assertThat(pageview.agent()).as("agent")
                .isEqualTo(new UserAgents.Agent("Firefox", "133", "Linux", "", "desktop", false));
        assertThat(pageview.timestamp()).as("timestamp").isEqualTo(received);
        assertThat(pageview.localDate()).as("local date").isEqualTo(LocalDate.of(2026, 12, 17));
        final EnrichedEvent signup = enriched.get(1);
        assertThat(signup.page()).as("custom event without url").isEqualTo(PageUrls.Page.NONE);
        assertThat(signup.channel()).as("channel without referrer").isEqualTo("direct");
        assertThat(signup.location().countryCode()).as("country").isEqualTo("GB");
    }

    @ParameterizedTest(name = "{0} in {1} -> {2}")
    @CsvSource({
        "2026-12-16T22:59:59Z, Europe/Berlin, 2026-12-16",
        "2026-12-16T23:00:00Z, Europe/Berlin, 2026-12-17",
        "2026-12-17T04:59:59Z, America/New_York, 2026-12-16",
        "2026-12-17T05:00:00Z, America/New_York, 2026-12-17",
        "2026-12-16T10:00:00Z, Pacific/Kiritimati, 2026-12-17",
        "2026-12-16T23:59:59Z, UTC, 2026-12-16",
        "2026-03-29T00:59:59Z, Europe/Berlin, 2026-03-29",
        "2026-12-16T23:00:00Z, Not/A_Zone, 2026-12-16"
    })
    void shouldTakeTheLocalDateInTheSiteTimezone(final Instant received, final String timezone,
            final LocalDate localDate) {
        // WHEN
        final EnrichedEvent enriched = ENRICHER.enrich(site(timezone), InetAddress.ofLiteral("10.0.0.1"), FIREFOX,
                List.of(event("pageview", "https://shop.example.com/", null, received))).getFirst();

        // THEN
        assertThat(enriched.localDate()).isEqualTo(localDate);
    }

    @Test
    void shouldMarkEveryEventOfABotAndKeepItsCountryUnknownForPrivateAddresses() {
        // WHEN
        final List<EnrichedEvent> enriched = ENRICHER.enrich(site("UTC"), InetAddress.ofLiteral("10.0.0.1"),
                "curl/8.7.1", List.of(event("pageview", "https://shop.example.com/", null, Instant.now())));

        // THEN
        assertThat(enriched.getFirst().agent().bot()).as("bot").isTrue();
        assertThat(enriched.getFirst().location().countryCode()).as("country").isEmpty();
    }

    private static long visitorId(final ResolvedTrackingKey site, final Instant received) {
        return visitorId(ENRICHER, site, received);
    }

    private static long visitorId(final EventEnricher enricher, final ResolvedTrackingKey site,
            final Instant received) {
        return enricher.enrich(site, InetAddress.ofLiteral("81.2.69.142"), FIREFOX,
                List.of(event("pageview", "https://shop.example.com/", null, received))).getFirst().visitorId();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
        Europe/Berlin    | 2026-12-17T00:00:00Z | 2026-12-17T22:59:59Z | 2026-12-17T23:00:00Z
        America/New_York | 2026-12-17T05:00:00Z | 2026-12-18T04:59:59Z | 2026-12-18T05:00:00Z
        Asia/Kolkata     | 2026-12-16T18:30:00Z | 2026-12-17T18:29:59Z | 2026-12-17T18:30:00Z
        Europe/Berlin    | 2026-03-29T00:00:00Z | 2026-03-29T21:59:59Z | 2026-03-29T22:00:00Z
        """)
    void shouldChangeTheVisitorIdAtMidnightInTheSiteTimezoneUnlessTheVisitGoesOn(final String timezone,
            final Instant startOfDay,
            final Instant endOfDay, final Instant nextDay) {
        // GIVEN
        final ResolvedTrackingKey site = site(timezone);

        // WHEN
        final long first = visitorId(site, startOfDay);

        // THEN
        assertThat(visitorId(site, endOfDay)).as("the same local day").isEqualTo(first);
        final EventEnricher restarted = new EventEnricher(UserAgentsTests.USER_AGENTS, COUNTRIES,
                VisitorIdsTests.visitorIds());
        assertThat(visitorId(restarted, site, nextDay)).as("the next local day").isNotEqualTo(first);
        assertThat(visitorId(site, nextDay)).as("the next local day, a second after the last event: carried over")
                .isEqualTo(first);
    }

    @Test
    void shouldHashTheVisitorWithTheSiteAndLocalDateOfTheEvent() {
        // GIVEN: 23:30 UTC is already the next day in Berlin
        final ResolvedTrackingKey site = site("Europe/Berlin");
        final Instant received = Instant.parse("2026-12-17T23:30:00Z");

        // WHEN
        final EnrichedEvent event = ENRICHER.enrich(site, InetAddress.ofLiteral("81.2.69.142"), FIREFOX,
                List.of(event("pageview", "https://shop.example.com/", null, received))).getFirst();

        // THEN
        assertThat(event.visitorId()).isEqualTo(VisitorIdsTests.visitorIds().of(site.siteId(),
                LocalDate.of(2026, 12, 18), InetAddress.ofLiteral("81.2.69.142"), FIREFOX));
    }

    @Test
    void shouldPassNoAddressOrUserAgentOn() {
        // GIVEN
        final InetAddress client = InetAddress.ofLiteral("2001:218::7");

        // WHEN
        final EnrichedEvent event = ENRICHER.enrich(site("UTC"), client, FIREFOX,
                List.of(event("pageview", "https://shop.example.com/", null, Instant.now()))).getFirst();

        // THEN: no component can hold an address, and the event does not mention it or the user agent
        assertThat(Arrays.stream(EnrichedEvent.class.getRecordComponents()).map(RecordComponent::getType))
                .doesNotContain(InetAddress.class, Object.class, String[].class);
        assertThat(event.toString()).doesNotContain("2001:218", "Mozilla", "X11");
    }

    @Nested
    class Server {

        private static ValidatedEvent serverEvent(final Instant timestamp, final Instant receivedAt,
                final ValidatedEvent.Context context) {
            return new ValidatedEvent(UUID.fromString("0193b9e2-6c1d-7c4a-9f2e-000000000002"), "signup", null, null,
                    timestamp, receivedAt, null, null, ValidatedEvent.Properties.NONE, false, false, context);
        }

        @Test
        void shouldUseTheTimestampAndEndUserContextOfTheEvent() {
            // GIVEN
            final Instant received = Instant.parse("2026-12-17T10:00:00Z");
            final Instant happened = Instant.parse("2026-12-15T23:30:00Z");
            final ResolvedTrackingKey site = site("Europe/Berlin");
            final InetAddress endUser = InetAddress.ofLiteral("81.2.69.142");

            // WHEN
            final EnrichedEvent event = ENRICHER.enrichServer(site, InetAddress.ofLiteral("10.0.0.9"),
                    List.of(serverEvent(happened, received, new ValidatedEvent.Context(endUser, FIREFOX))))
                    .getFirst();

            // THEN
            assertThat(event.timestamp()).as("timestamp").isEqualTo(happened);
            assertThat(event.localDate()).as("local date of the event").isEqualTo(LocalDate.of(2026, 12, 16));
            assertThat(event.location().countryCode()).as("country of the end user").isEqualTo("GB");
            assertThat(event.agent().browser()).as("browser of the end user").isEqualTo("Firefox");
            assertThat(event.visitorId()).as("visitor of the end user, salted with the receive date")
                    .isEqualTo(VisitorIdsTests.visitorIds().of(site.siteId(), LocalDate.of(2026, 12, 17), endUser,
                            FIREFOX));
        }

        @Test
        void shouldFallBackToTheServerAndAnUnknownAgentWithoutContext() {
            // GIVEN
            final Instant received = Instant.parse("2026-12-17T10:00:00Z");
            final ResolvedTrackingKey site = site("UTC");
            final InetAddress server = InetAddress.ofLiteral("81.2.69.142");

            // WHEN
            final EnrichedEvent event = ENRICHER.enrichServer(site, server,
                    List.of(serverEvent(received, received, null))).getFirst();

            // THEN
            assertThat(event.agent()).as("unknown agent, not a bot").isEqualTo(EventEnricher.UNKNOWN_AGENT);
            assertThat(event.agent().bot()).as("bot").isFalse();
            assertThat(event.location()).as("no location from the server").isEqualTo(Locations.Location.UNKNOWN);
            assertThat(event.visitorId()).as("one visitor per server")
                    .isEqualTo(VisitorIdsTests.visitorIds().of(site.siteId(), LocalDate.of(2026, 12, 17), server,
                            null));
        }
    }
}

package com.openmetrics.ingest;

import com.openmetrics.sites.trackingkeys.ResolvedTrackingKey;
import java.net.InetAddress;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Enriches the accepted events of a tracking request before they are written (docs/ARCHITECTURE.md, section 5.4):
 * browser, operating system, device and bot flag from the user agent ({@link UserAgents}), the country, region and
 * city from the client address ({@link Locations}), hostname, path and UTM parameters from the page URL and host and
 * path from the referrer ({@link PageUrls}), the channel ({@link Channels}), the local date in the site's timezone
 * and the visitor hash of that date, or of the previous date for a visit that goes on past midnight
 * ({@link VisitorIds}).
 *
 * <p>The client address and the user agent are the same for every event of a request, so they are looked up once.
 * Neither is part of the result: only what is derived from them.
 */
@Component
class EventEnricher {

    private final UserAgents userAgents;

    private final Locations locations;

    private final VisitorIds visitorIds;

    EventEnricher(final UserAgents userAgents, final Locations locations, final VisitorIds visitorIds) {
        this.userAgents = Objects.requireNonNull(userAgents, "userAgents must not be null");
        this.locations = Objects.requireNonNull(locations, "locations must not be null");
        this.visitorIds = Objects.requireNonNull(visitorIds, "visitorIds must not be null");
    }

    /**
     * Enriches the events of one request.
     *
     * @param site the site and environment of the request's key
     * @param client the client address
     * @param userAgent the {@code User-Agent} header, or {@code null}
     * @param events the accepted events
     * @return the events in the same order, enriched
     * @throws org.springframework.dao.DataAccessException if a visitor salt cannot be read or created
     */
    List<EnrichedEvent> enrich(final ResolvedTrackingKey site, final InetAddress client,
            final @Nullable String userAgent, final List<ValidatedEvent> events) {
        Objects.requireNonNull(site, "site must not be null");
        Objects.requireNonNull(client, "client must not be null");
        Objects.requireNonNull(events, "events must not be null");
        final UserAgents.Agent agent = userAgents.parse(userAgent);
        final Locations.Location location = locations.of(client);
        final ZoneId zone = zone(site.timezone());
        // The events of a request share their receive time, so there is one local date and one hash per request.
        final Map<LocalDate, Long> visitors = new HashMap<>();
        return events.stream().map(event -> {
            final LocalDate localDate = LocalDate.ofInstant(event.receivedAt(), zone);
            final long visitorId = visitors.computeIfAbsent(localDate,
                    date -> visitorIds.of(site.siteId(), zone, event.receivedAt(), client, userAgent));
            final PageUrls.Page page = PageUrls.page(event.url());
            final PageUrls.Referrer referrer = PageUrls.referrer(event.referrer());
            // Browser events: the receive time is the event time (tracking protocol, timestamp).
            return new EnrichedEvent(event, localDate, event.receivedAt(), visitorId, page, referrer,
                    Channels.classify(page.utm(), referrer.host(), site.hostnames()), location, agent);
        }).toList();
    }

    /** The site's timezone; the sites module only stores valid ones, so UTC is a last resort. */
    private static ZoneId zone(final String timezone) {
        try {
            return ZoneId.of(timezone);
        } catch (final DateTimeException exception) {
            return ZoneOffset.UTC;
        }
    }
}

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
 * <p>Browser events: the client address and the user agent are the same for every event of a request, so they are
 * looked up once. Server events (sent with a secret API key) carry the end user's address and user agent in their
 * {@code context}, each event its own; the event time is the event's {@code timestamp}. Neither the address nor the
 * user agent is part of the result: only what is derived from them.
 */
@Component
class EventEnricher {

    /** The agent of a server event without {@code context.user_agent}: unknown, and not a bot. */
    static final UserAgents.Agent UNKNOWN_AGENT = new UserAgents.Agent("", "", "", "", "", false);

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
        final Locations.Location location = locations.of(client).at(site.locationPrecision());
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

    /**
     * Enriches the events of a request sent with a secret API key. Each event is enriched from its own
     * {@code context}: the country, region and city from {@code context.ip} (unknown without it), the browser,
     * operating system and device from {@code context.user_agent} (unknown, and not a bot, without it, since a
     * server's request has no end user's agent). The visitor hash takes the context's address and user agent, or the
     * connection's address for a missing one, so events without context share one visitor per server and day. The
     * hash uses the salt of the receive date, since the salts of past dates are deleted (section 6.1); the local
     * date is the date of the event's {@code timestamp}.
     *
     * @param site the site and environment of the request's tracking key
     * @param connection the address the request came from
     * @param events the accepted events
     * @return the events in the same order, enriched
     * @throws org.springframework.dao.DataAccessException if a visitor salt cannot be read or created
     */
    List<EnrichedEvent> enrichServer(final ResolvedTrackingKey site, final InetAddress connection,
            final List<ValidatedEvent> events) {
        Objects.requireNonNull(site, "site must not be null");
        Objects.requireNonNull(connection, "connection must not be null");
        Objects.requireNonNull(events, "events must not be null");
        final ZoneId zone = zone(site.timezone());
        return events.stream().map(event -> {
            final ValidatedEvent.@Nullable Context context = event.context();
            final @Nullable InetAddress ip = context == null ? null : context.ip();
            final @Nullable String userAgent = context == null ? null : context.userAgent();
            final UserAgents.Agent agent = userAgent == null ? UNKNOWN_AGENT : userAgents.parse(userAgent);
            final Locations.Location location = ip == null ? Locations.Location.UNKNOWN
                    : locations.of(ip).at(site.locationPrecision());
            final long visitorId = visitorIds.of(site.siteId(), zone, event.receivedAt(), ip == null ? connection : ip,
                    userAgent);
            final PageUrls.Page page = PageUrls.page(event.url());
            final PageUrls.Referrer referrer = PageUrls.referrer(event.referrer());
            return new EnrichedEvent(event, LocalDate.ofInstant(event.timestamp(), zone), event.timestamp(), visitorId,
                    page, referrer, Channels.classify(page.utm(), referrer.host(), site.hostnames()), location, agent);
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

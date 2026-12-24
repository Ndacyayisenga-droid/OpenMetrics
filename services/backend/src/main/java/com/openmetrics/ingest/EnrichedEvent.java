package com.openmetrics.ingest;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * An accepted event with what ingest derived for it (docs/ARCHITECTURE.md, section 8.2): the columns of the
 * {@code events} table. Text that is not known is an empty string.
 *
 * @param event the validated event
 * @param localDate the site-local date at receive time
 * @param timestamp the event time: the receive time for browser events
 * @param visitorId the daily salted visitor hash ({@link VisitorIds})
 * @param page the page URL's hostname, path and campaign parameters
 * @param referrer the referrer's host and path
 * @param channel how the visitor arrived ({@link Channels})
 * @param location the country, region and city of the client address ({@link Locations})
 * @param agent the browser, operating system, device type and whether the client is a bot
 */
record EnrichedEvent(ValidatedEvent event, LocalDate localDate, Instant timestamp, long visitorId,
        PageUrls.Page page, PageUrls.Referrer referrer, String channel, Locations.Location location, UserAgents.Agent agent) {

    EnrichedEvent {
        Objects.requireNonNull(event, "event must not be null");
        Objects.requireNonNull(localDate, "localDate must not be null");
        Objects.requireNonNull(timestamp, "timestamp must not be null");
        Objects.requireNonNull(page, "page must not be null");
        Objects.requireNonNull(referrer, "referrer must not be null");
        Objects.requireNonNull(channel, "channel must not be null");
        Objects.requireNonNull(location, "location must not be null");
        Objects.requireNonNull(agent, "agent must not be null");
    }
}

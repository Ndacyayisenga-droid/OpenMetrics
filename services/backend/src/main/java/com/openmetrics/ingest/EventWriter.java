package com.openmetrics.ingest;

import java.util.List;

/**
 * The event-storage boundary: the only way events leave the ingest module (docs/ARCHITECTURE.md, section 5.3).
 *
 * <p>An event counts as accepted only when {@link #write} returned without an exception (section 7.3).
 */
interface EventWriter {

    /**
     * Stores events.
     *
     * @param source the site and environment of the events, from the request's tracking key
     * @param events the events of one request that passed validation, enriched
     */
    void write(EventSource source, List<EnrichedEvent> events);
}

package com.openelements.openmetrics.ingest;

import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * The event-storage boundary: the only way events leave the ingest module (docs/ARCHITECTURE.md, section 5.3).
 *
 * <p>An event counts as accepted only when {@link #write} returned without an exception (section 7.3).
 */
interface EventWriter {

    /**
     * Stores events.
     *
     * @param events the events of one request that passed validation, as sent
     */
    void write(List<JsonNode> events);
}

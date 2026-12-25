package com.openmetrics.ingest;

import java.time.Instant;
import java.util.List;

/**
 * Where ingest records rejected and warned events for the Diagnostics API (docs/ARCHITECTURE.md feature D4).
 *
 * <p>Recording is best effort: it never throws, so a tracking request is answered the same whether or not its
 * diagnostics were recorded.
 */
interface DiagnosticsWriter {

    /**
     * Records the rejected and warned events of one request.
     *
     * @param source the site and environment, from the request's tracking key
     * @param receivedAt when the request was received
     * @param diagnostics the events' diagnostics; nothing happens if it is empty
     */
    void write(EventSource source, Instant receivedAt, List<Diagnostic> diagnostics);
}

package com.openmetrics.ingest;

import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Stand-in storage until events are written to ClickHouse (#52): counts the events and discards them. Events are
 * never logged, because they may carry personal data.
 */
@Component
class DiscardingEventWriter implements EventWriter {

    private static final Logger LOG = LoggerFactory.getLogger(DiscardingEventWriter.class);

    @Override
    public void write(final EventSource source, final List<ValidatedEvent> events) {
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(events, "events must not be null");
        LOG.debug("Discarded {} events: event storage is not implemented yet", events.size());
    }
}

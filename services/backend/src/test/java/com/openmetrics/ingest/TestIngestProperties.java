package com.openmetrics.ingest;

import java.util.HashMap;
import java.util.Map;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

/** Ingest settings for tests: the defaults, with some settings changed, bound as Spring binds them. */
final class TestIngestProperties {

    private TestIngestProperties() {
    }

    /**
     * Binds settings.
     *
     * @param settings names below {@code openmetrics.ingest} and their values, alternating, for example
     *     {@code "max-concurrent-requests", "1"}
     * @return the defaults with these settings changed
     */
    static IngestProperties of(final String... settings) {
        final Map<String, String> values = new HashMap<>();
        for (int i = 0; i < settings.length; i += 2) {
            values.put("openmetrics.ingest." + settings[i], settings[i + 1]);
        }
        return new Binder(new MapConfigurationPropertySource(values))
                .bindOrCreate("openmetrics.ingest", IngestProperties.class);
    }
}

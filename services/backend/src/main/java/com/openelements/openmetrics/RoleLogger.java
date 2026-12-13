package com.openelements.openmetrics;

import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Logs the configured {@link Role} once the application is ready to serve requests. */
@Component
class RoleLogger {

    private static final Logger LOG = LoggerFactory.getLogger(RoleLogger.class);

    private final OpenMetricsProperties properties;

    RoleLogger(final OpenMetricsProperties properties) {
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
    }

    @EventListener(ApplicationReadyEvent.class)
    void logRole() {
        LOG.info("OpenMetrics backend running in role {}", properties.role());
    }
}

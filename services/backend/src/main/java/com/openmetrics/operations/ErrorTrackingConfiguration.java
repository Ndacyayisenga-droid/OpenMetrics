package com.openmetrics.operations;

import ch.qos.logback.classic.LoggerContext;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Component;

/**
 * Attaches the {@link ErrorTrackingAppender} to the root logger when error tracking is configured, and removes it
 * on shutdown, before the reporter sends what is still queued. Without a DSN nothing is attached and nothing is sent.
 */
@Component
class ErrorTrackingConfiguration implements InitializingBean, DisposableBean {

    private static final Logger LOG = LoggerFactory.getLogger(ErrorTrackingConfiguration.class);

    private final ErrorReporter reporter;

    ErrorTrackingConfiguration(final ErrorReporter reporter) {
        this.reporter = Objects.requireNonNull(reporter, "reporter must not be null");
    }

    @Override
    public void afterPropertiesSet() {
        if (!reporter.enabled()) {
            LOG.info("Error tracking is off: OPENMETRICS_OPERATIONS_ERROR_TRACKING_DSN is not set");
            return;
        }
        if (LoggerFactory.getILoggerFactory() instanceof LoggerContext context) {
            final ErrorTrackingAppender appender = new ErrorTrackingAppender(reporter);
            appender.setContext(context);
            appender.start();
            context.getLogger(Logger.ROOT_LOGGER_NAME).addAppender(appender);
            LOG.info("Error tracking is on: errors are reported without IP addresses, headers or request data");
        }
    }

    @Override
    public void destroy() {
        if (LoggerFactory.getILoggerFactory() instanceof LoggerContext context) {
            context.getLogger(Logger.ROOT_LOGGER_NAME).detachAppender(ErrorTrackingAppender.NAME);
        }
    }
}

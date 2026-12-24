package com.openmetrics.operations;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

class ErrorTrackingAppenderTests {

    /** What the appender reported. */
    record Reported(String logger, String message, @Nullable Throwable throwable, @Nullable String requestId) {
    }

    /** A reporter that records instead of sending. */
    static final class RecordingReporter extends ErrorReporter {

        final List<Reported> reported = new ArrayList<>();

        RecordingReporter() {
            super(new OperationsProperties("", "test", "", Duration.ofMinutes(5), 100, 0.01, 0.1, 0.05, 0.85));
        }

        @Override
        void reportError(final String logger, final String message, final @Nullable Throwable throwable,
                final @Nullable String requestId) {
            reported.add(new Reported(logger, message, throwable, requestId));
        }
    }

    private static LoggerContext context() {
        final LoggerContext context = new LoggerContext();
        context.setMDCAdapter(MDC.getMDCAdapter());
        context.start();
        return context;
    }

    private static Logger logger(final LoggerContext context, final String name, final RecordingReporter reporter) {
        final ErrorTrackingAppender appender = new ErrorTrackingAppender(reporter);
        appender.setContext(context);
        appender.start();
        context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME).addAppender(appender);
        return context.getLogger(name);
    }

    @Test
    void shouldReportErrorsWithTheirExceptionAndRequestId() {
        // GIVEN
        final RecordingReporter reporter = new RecordingReporter();
        final Logger logger = logger(context(), "com.openmetrics.Jobs", reporter);
        final IllegalStateException exception = new IllegalStateException("boom");

        // WHEN
        MDC.put("request_id", "req-9");
        try {
            logger.error("Job {} failed", "usage-metering", exception);
        } finally {
            MDC.remove("request_id");
        }

        // THEN
        assertThat(reporter.reported).containsExactly(
                new Reported("com.openmetrics.Jobs", "Job usage-metering failed", exception, "req-9"));
    }

    @Test
    void shouldIgnoreWarningsAndTheReportersOwnMessages() {
        // GIVEN
        final RecordingReporter reporter = new RecordingReporter();
        final LoggerContext context = context();
        final Logger application = logger(context, "com.openmetrics.Jobs", reporter);

        // WHEN
        application.warn("Lock not released");
        context.getLogger(ErrorReporter.class).error("Error tracking could not be reached");

        // THEN
        assertThat(reporter.reported).isEmpty();
    }
}

package com.openmetrics.operations;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.ThrowableProxy;
import ch.qos.logback.core.AppenderBase;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Reports every log event at level ERROR to error tracking ({@link ErrorReporter}), with its exception and the
 * request ID of the request it was logged in ({@code request_id} in the MDC, set by {@code RequestIdFilter}). Errors
 * are what the backend logs for unhandled exceptions in requests and failed scheduled jobs. The error reporter's own
 * messages are never reported, so a failing error tracker cannot report itself in a loop.
 */
final class ErrorTrackingAppender extends AppenderBase<ILoggingEvent> {

    static final String NAME = "ERROR_TRACKING";

    private final ErrorReporter reporter;

    ErrorTrackingAppender(final ErrorReporter reporter) {
        this.reporter = Objects.requireNonNull(reporter, "reporter must not be null");
        setName(NAME);
    }

    @Override
    protected void append(final ILoggingEvent event) {
        if (!event.getLevel().isGreaterOrEqual(Level.ERROR)
                || event.getLoggerName().equals(ErrorReporter.class.getName())) {
            return;
        }
        reporter.reportError(event.getLoggerName(), event.getFormattedMessage(), throwable(event.getThrowableProxy()),
                event.getMDCPropertyMap().get("request_id"));
    }

    private static @Nullable Throwable throwable(final @Nullable IThrowableProxy proxy) {
        return proxy instanceof ThrowableProxy throwableProxy ? throwableProxy.getThrowable() : null;
    }
}

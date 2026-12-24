package com.openmetrics.operations;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The operational alerts (docs/operations.md, "Alerts"). Every {@link OperationsProperties#alertInterval()} this
 * instance compares its counters with the previous check and sends an alert to error tracking, and logs it as a
 * warning, when in that interval
 * <ul>
 *   <li>{@code tracking_unavailable}: more than {@link OperationsProperties#unavailableRate()} of the tracking
 *       requests were answered with {@code 503} (Spring's {@code http.server.requests} for {@value #TRACKING_URI});</li>
 *   <li>{@code events_rejected}: more than {@link OperationsProperties#rejectionRate()} of the received events were
 *       rejected with a reason code ({@value #INGEST_EVENTS}, outcome {@code rejected});</li>
 *   <li>{@code events_duplicated}: more than {@link OperationsProperties#duplicateRate()} of them were retries of
 *       stored events (outcome {@code retried});</li>
 *   <li>{@code ledger_deviation}: the usage reconciliation found a deviation ({@value #LEDGER_DEVIATIONS});</li>
 * </ul>
 * and at every check when more than {@link OperationsProperties#diskUsage()} of the disk is in use
 * ({@code disk_usage}). The rates are judged only with at least {@link OperationsProperties#minTrackingRequests()}
 * requests or events in the interval. The counters belong to this instance, so the first check after a start only
 * records them; with several instances, each judges its own. The error tracker groups an alert's repeats and
 * notifies once.
 */
@Component
class OperationalAlerts {

    static final String TRACKING_URI = "/t/v1/events";

    /** Counted by the ingest module, tag {@code outcome}: stored, bot, retried or rejected. */
    static final String INGEST_EVENTS = "openmetrics.ingest.events";

    /** Counted by the usage module. */
    static final String LEDGER_DEVIATIONS = "openmetrics.usage.reconciliation.deviations";

    private static final Logger LOG = LoggerFactory.getLogger(OperationalAlerts.class);

    /** An alert. */
    record Alert(String name, String message, Map<String, Object> data) {
    }

    /** The counters at one check. */
    record Snapshot(double requests, double unavailable, double events, double rejected, double retried,
            double deviations) {
    }

    private final MeterRegistry meters;

    private final ErrorReporter reporter;

    private final OperationsProperties properties;

    private final File disk;

    private @Nullable Snapshot previous;

    @Autowired
    OperationalAlerts(final MeterRegistry meters, final ErrorReporter reporter, final OperationsProperties properties) {
        this(meters, reporter, properties, new File("/"));
    }

    OperationalAlerts(final MeterRegistry meters, final ErrorReporter reporter, final OperationsProperties properties,
            final File disk) {
        this.meters = Objects.requireNonNull(meters, "meters must not be null");
        this.reporter = Objects.requireNonNull(reporter, "reporter must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.disk = Objects.requireNonNull(disk, "disk must not be null");
    }

    /** Checks the alerts every interval. */
    @Scheduled(fixedDelayString = "${openmetrics.operations.alert-interval:5m}",
            initialDelayString = "${openmetrics.operations.alert-interval:5m}")
    void run() {
        check();
    }

    /**
     * Checks the alerts and sends those that fire.
     *
     * @return the alerts that fired
     */
    List<Alert> check() {
        final Snapshot now = snapshot();
        final List<Alert> alerts = new ArrayList<>();
        if (previous != null) {
            alerts.addAll(compare(previous, now));
        }
        previous = now;
        diskAlert().ifPresent(alerts::add);
        for (final Alert alert : alerts) {
            LOG.warn("Alert {}: {}", alert.name(), alert.message());
            reporter.reportAlert(alert.name(), alert.message(), alert.data());
        }
        return alerts;
    }

    private List<Alert> compare(final Snapshot before, final Snapshot after) {
        final List<Alert> alerts = new ArrayList<>();
        final double requests = after.requests() - before.requests();
        final double events = after.events() - before.events();
        rate("tracking_unavailable", "tracking requests answered with 503", after.unavailable() - before.unavailable(),
                requests, properties.unavailableRate()).ifPresent(alerts::add);
        rate("events_rejected", "received events rejected", after.rejected() - before.rejected(), events,
                properties.rejectionRate()).ifPresent(alerts::add);
        rate("events_duplicated", "received events that were retries of stored ones", after.retried() - before.retried(),
                events, properties.duplicateRate()).ifPresent(alerts::add);
        final double deviations = after.deviations() - before.deviations();
        if (deviations > 0) {
            alerts.add(new Alert("ledger_deviation", String.format(Locale.ROOT,
                    "The usage reconciliation found %.0f deviation(s) between the ledger and the stored events; see the "
                            + "usage module's log", deviations), Map.of("deviations", deviations)));
        }
        return alerts;
    }

    private Optional<Alert> rate(final String name, final String what, final double part, final double total,
            final double threshold) {
        if (total < properties.minTrackingRequests() || part / total <= threshold) {
            return Optional.empty();
        }
        return Optional.of(new Alert(name, String.format(Locale.ROOT, "%.1f %% of %s in the last %s (%.0f of %.0f; "
                + "alert above %.1f %%)", 100 * part / total, what, properties.alertInterval(), part, total, 100 * threshold),
                Map.of("count", part, "total", total, "rate", part / total, "threshold", threshold)));
    }

    private Optional<Alert> diskAlert() {
        final long total = disk.getTotalSpace();
        if (total <= 0) {
            return Optional.empty();
        }
        final double used = 1 - (double) disk.getUsableSpace() / total;
        if (used <= properties.diskUsage()) {
            return Optional.empty();
        }
        return Optional.of(new Alert("disk_usage", String.format(Locale.ROOT,
                "%.1f %% of the disk is in use (alert above %.1f %%); free space before the databases stop writing",
                100 * used, 100 * properties.diskUsage()), Map.of("used", used, "threshold", properties.diskUsage())));
    }

    private Snapshot snapshot() {
        return new Snapshot(
                trackingRequests(status -> true),
                trackingRequests("503"::equals),
                ingestEvents(outcome -> true),
                ingestEvents("rejected"::equals),
                ingestEvents("retried"::equals),
                meters.find(LEDGER_DEVIATIONS).counters().stream().mapToDouble(Counter::count).sum());
    }

    private double trackingRequests(final Predicate<String> status) {
        return meters.find("http.server.requests").tag("uri", TRACKING_URI).timers().stream()
                .filter(timer -> status.test(Objects.requireNonNullElse(timer.getId().getTag("status"), "")))
                .mapToDouble(Timer::count)
                .sum();
    }

    private double ingestEvents(final Predicate<String> outcome) {
        return meters.find(INGEST_EVENTS).counters().stream()
                .filter(counter -> outcome.test(Objects.requireNonNullElse(counter.getId().getTag("outcome"), "")))
                .mapToDouble(Counter::count)
                .sum();
    }
}

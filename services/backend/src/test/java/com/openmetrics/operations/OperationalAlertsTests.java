package com.openmetrics.operations;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class OperationalAlertsTests {

    /** A reporter that records alerts instead of sending them. */
    static final class RecordingReporter extends ErrorReporter {

        final List<String> alerts = new ArrayList<>();

        RecordingReporter() {
            super(properties());
        }

        @Override
        void reportAlert(final String name, final String message, final Map<String, Object> data) {
            alerts.add(name);
        }
    }

    /** A disk with the given share in use. */
    static final class Disk extends File {

        private static final long serialVersionUID = 1L;

        private final double used;

        Disk(final double used) {
            super("/");
            this.used = used;
        }

        @Override
        public long getTotalSpace() {
            return 1_000_000;
        }

        @Override
        public long getUsableSpace() {
            return (long) (1_000_000 * (1 - used));
        }
    }

    private static OperationsProperties properties() {
        return new OperationsProperties("", "test", "", Duration.ofMinutes(5), 100, 0.01, 0.10, 0.05, 0.85);
    }

    private final MeterRegistry meters = new SimpleMeterRegistry();

    private final RecordingReporter reporter = new RecordingReporter();

    private void requests(final String status, final int count) {
        final Timer timer = Timer.builder("http.server.requests").tag("uri", OperationalAlerts.TRACKING_URI)
                .tag("status", status).tag("method", "POST").register(meters);
        for (int i = 0; i < count; i++) {
            timer.record(Duration.ofMillis(3));
        }
    }

    private void events(final String outcome, final int count) {
        Counter.builder(OperationalAlerts.INGEST_EVENTS).tag("outcome", outcome).register(meters).increment(count);
    }

    private List<String> check(final OperationalAlerts alerts) {
        return alerts.check().stream().map(OperationalAlerts.Alert::name).toList();
    }

    @Test
    void shouldOnlyRecordTheCountersAtTheFirstCheck() {
        // GIVEN
        final OperationalAlerts alerts = new OperationalAlerts(meters, reporter, properties(), new Disk(0.5));
        requests("503", 1000);

        // WHEN / THEN
        assertThat(check(alerts)).isEmpty();
    }

    @Test
    void shouldAlertOnTheRatesOfTheLastInterval() {
        // GIVEN
        final OperationalAlerts alerts = new OperationalAlerts(meters, reporter, properties(), new Disk(0.5));
        requests("503", 1000);
        events("rejected", 1000);
        check(alerts);

        // WHEN: 2 % unavailable, 11 % rejected, 6 % retried
        requests("202", 980);
        requests("503", 20);
        events("stored", 830);
        events("rejected", 110);
        events("retried", 60);

        // THEN
        assertThat(check(alerts)).containsExactly("tracking_unavailable", "events_rejected", "events_duplicated");
        assertThat(reporter.alerts).containsExactly("tracking_unavailable", "events_rejected", "events_duplicated");
    }

    @Test
    void shouldNotAlertAtOrBelowTheThresholds() {
        // GIVEN
        final OperationalAlerts alerts = new OperationalAlerts(meters, reporter, properties(), new Disk(0.85));
        check(alerts);

        // WHEN: exactly 1 %, 10 % and 5 %
        requests("202", 990);
        requests("503", 10);
        events("stored", 850);
        events("rejected", 100);
        events("retried", 50);

        // THEN
        assertThat(check(alerts)).isEmpty();
    }

    @Test
    void shouldNotJudgeRatesOfTooFewRequests() {
        // GIVEN
        final OperationalAlerts alerts = new OperationalAlerts(meters, reporter, properties(), new Disk(0.5));
        check(alerts);

        // WHEN
        requests("503", 99);
        events("rejected", 99);

        // THEN
        assertThat(check(alerts)).isEmpty();
    }

    @Test
    void shouldAlertOnLedgerDeviationsAndAFullDisk() {
        // GIVEN
        final OperationalAlerts alerts = new OperationalAlerts(meters, reporter, properties(), new Disk(0.9));
        Counter.builder(OperationalAlerts.LEDGER_DEVIATIONS).register(meters);
        assertThat(check(alerts)).as("the disk is judged at every check").containsExactly("disk_usage");

        // WHEN
        meters.counter(OperationalAlerts.LEDGER_DEVIATIONS).increment();

        // THEN
        assertThat(check(alerts)).containsExactly("ledger_deviation", "disk_usage");
    }

    @Test
    void shouldCountOnlyTheTrackingEndpoint() {
        // GIVEN
        final OperationalAlerts alerts = new OperationalAlerts(meters, reporter, properties(), new Disk(0.5));
        check(alerts);

        // WHEN
        Timer.builder("http.server.requests").tag("uri", "/api/v1/sites").tag("status", "503").register(meters)
                .record(Duration.ofMillis(1));
        requests("202", 200);

        // THEN
        assertThat(check(alerts)).isEmpty();
    }
}

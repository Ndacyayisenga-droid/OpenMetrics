package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import com.openmetrics.Jobs;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The job {@link FxRates} against ClickHouse, with the ECB's files served by a local server: the whole history into an
 * empty table, the last 90 days afterwards, the history again when the table's rates are old, reloaded rates replacing
 * the earlier ones, and a failed download loading nothing.
 */
@SpringBootTest
class FxRatesIntegrationTests extends AbstractIntegrationTest {

    /** The day after the fixtures' latest date. */
    private static final Instant NOW = Instant.parse("2026-12-25T08:00:00Z");

    @Autowired
    @ClickHouse
    private DataSource clickHouse;

    @Autowired
    private Jobs jobs;

    private HttpServer server;

    private final List<String> requested = new CopyOnWriteArrayList<>();

    /** The files served, by name; others answer 404. */
    private final Map<String, byte[]> files = new ConcurrentHashMap<>();

    private JdbcTemplate rates;

    @BeforeEach
    void startTheServer() throws IOException {
        rates = new JdbcTemplate(clickHouse);
        rates.update("TRUNCATE TABLE fx_rates");
        files.put(FxRates.HISTORY, fixture("history.xml"));
        files.put(FxRates.RECENT, fixture("recent.xml"));
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/stats/eurofxref/", exchange -> {
            final String name = exchange.getRequestURI().getPath().substring("/stats/eurofxref/".length());
            requested.add(name);
            final byte[] body = files.get(name);
            exchange.sendResponseHeaders(body == null ? 404 : 200, body == null ? -1 : body.length);
            if (body != null) {
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(body);
                }
            }
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopTheServer() {
        server.stop(0);
        rates.update("TRUNCATE TABLE fx_rates");
    }

    @Test
    void shouldLoadTheWholeHistoryIntoAnEmptyTableAndTheRecentRatesAfterwards() {
        // WHEN
        fxRates(NOW).load();

        // THEN
        assertThat(requested).as("files downloaded").containsExactly(FxRates.HISTORY);
        assertThat(rate("USD", "1999-01-04")).as("a rate of 1999").isEqualByComparingTo("1.1789");
        assertThat(count()).as("rates").isEqualTo(4);

        // WHEN
        fxRates(NOW).load();

        // THEN
        assertThat(requested).as("files downloaded").containsExactly(FxRates.HISTORY, FxRates.RECENT);
        assertThat(rate("CZK", "2026-12-23")).as("a rate of the 90-day file").isEqualByComparingTo("24.5");
        assertThat(count()).as("distinct rates: 4 + 6, 2 of them in both files").isEqualTo(8);
    }

    @Test
    void shouldLoadTheHistoryAgainWhenTheLatestRateIsOld() {
        // GIVEN: the history is loaded; 81 days later, the job runs again
        fxRates(NOW).load();

        // WHEN
        fxRates(NOW.plus(Duration.ofDays(FxRates.HISTORY_AFTER_DAYS + 1))).load();

        // THEN
        assertThat(requested).as("files downloaded").containsExactly(FxRates.HISTORY, FxRates.HISTORY);
    }

    @Test
    void shouldReplaceARateThatIsLoadedAgain() {
        // GIVEN
        fxRates(NOW).load();
        files.put(FxRates.RECENT, new String(fixture("recent.xml"), StandardCharsets.UTF_8)
                .replace("rate=\"1.0695\"", "rate=\"1.0700\"").getBytes(StandardCharsets.UTF_8));

        // WHEN
        fxRates(NOW.plusSeconds(60)).load();

        // THEN
        assertThat(rate("USD", "2026-12-24")).as("the corrected rate").isEqualByComparingTo("1.07");
    }

    @Test
    void shouldLoadNothingWhenADownloadFails() {
        // GIVEN
        files.clear();

        // THEN
        assertThatThrownBy(() -> fxRates(NOW).load()).as("a missing file").isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("404");
        assertThat(count()).as("rates").isZero();
    }

    @Test
    void shouldRunAsAJob() {
        // WHEN
        fxRates(NOW).run();

        // THEN
        assertThat(count()).as("rates").isEqualTo(4);
    }

    private FxRates fxRates(final Instant now) {
        return new FxRates(clickHouse, new FxRatesProperties(
                URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/stats/eurofxref/"),
                Duration.ofSeconds(5)), jobs, Clock.fixed(now, ZoneOffset.UTC));
    }

    /** The latest rate loaded for a date, as revenue reports read it. */
    private BigDecimal rate(final String currency, final String date) {
        return Objects.requireNonNull(rates.queryForObject(
                "SELECT argMax(rate, loaded_at) FROM fx_rates WHERE currency = ? AND date = ?", BigDecimal.class,
                currency, LocalDate.parse(date).toString()));
    }

    private long count() {
        return Objects.requireNonNull(rates.queryForObject(
                "SELECT count() FROM (SELECT DISTINCT currency, date FROM fx_rates)", Long.class));
    }

    private static byte[] fixture(final String name) {
        try (InputStream file = Objects.requireNonNull(
                FxRatesIntegrationTests.class.getResourceAsStream("/fx-rates/" + name), name)) {
            return file.readAllBytes();
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}

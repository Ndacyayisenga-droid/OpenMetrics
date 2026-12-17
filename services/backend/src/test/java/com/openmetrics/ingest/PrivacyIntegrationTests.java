package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * No visitor IP address is kept anywhere (docs/ARCHITECTURE.md sections 8 and 15.2): known addresses are sent through
 * a trusted proxy on accepted, rejected, refused and rate-limited tracking requests, and must then be absent from
 * every ClickHouse table and its query log, from a PostgreSQL dump, from both database servers' logs, from the
 * application's log at DEBUG, and from the access log, which is turned on here and must not list tracking requests.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
    "openmetrics.ingest.trusted-proxies=127.0.0.1,::1",
    "openmetrics.ingest.rate-limit-window=60s",
    "openmetrics.ingest.rate-limit-per-client=2",
    "logging.level.com.openmetrics=DEBUG",
    "logging.level.org.springframework.web=DEBUG",
    "server.tomcat.accesslog.enabled=true",
    "server.tomcat.accesslog.buffered=false",
    "server.tomcat.accesslog.prefix=access",
    "server.tomcat.accesslog.suffix=.log",
    "server.tomcat.accesslog.file-date-format="})
@ExtendWith(OutputCaptureExtension.class)
class PrivacyIntegrationTests extends AbstractIntegrationTest {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private static final String IPV4 = "203.0.113.77";

    private static final String IPV6 = "2001:db8::77:1";

    /** The rate-limited client. */
    private static final String LIMITED = "198.51.100.23";

    /** Every spelling of the addresses that must not appear: as sent, and IPv6 as Java writes it in full. */
    private static final List<String> ADDRESSES = List.of(IPV4, IPV6, "2001:db8:0:0:0:0:77:1", LIMITED);

    private static final Path ACCESS_LOG;

    static {
        try {
            ACCESS_LOG = Files.createTempDirectory("access-log");
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    @DynamicPropertySource
    static void accessLog(final DynamicPropertyRegistry registry) {
        registry.add("server.tomcat.accesslog.directory", ACCESS_LOG::toString);
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    @ClickHouse
    private DataSource clickHouse;

    @Autowired
    private ObservedProperties catalogue;

    private TestSite site;

    @BeforeEach
    void createSite() {
        site = TestSite.create(jdbc, "shop.example.com");
    }

    @AfterEach
    void deleteSite() {
        site.delete(jdbc);
    }

    private int send(final String method, final String path, final String body, final String client)
            throws IOException, InterruptedException {
        return HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, BodyPublishers.ofString(body))
                .header("Content-Type", "text/plain")
                .header("Origin", "https://shop.example.com")
                .header("X-Forwarded-For", client)
                .build(), BodyHandlers.discarding()).statusCode();
    }

    private int track(final String body, final String client) throws IOException, InterruptedException {
        return send("POST", "/t/v1/events?key=" + site.key(), body, client);
    }

    private static String batch() {
        final String random = UUID.randomUUID().toString();
        return "{\"events\":[{\"event_id\":\"0193b9e2-6c1d-7" + random.substring(15, 18) + "-a"
                + random.substring(20) + "\",\"name\":\"signup\",\"url\":\"https://shop.example.com/?ip=" + IPV4
                + "\",\"properties\":{\"plan\":\"pro\"}}]}";
    }

    @Test
    void shouldKeepNoVisitorAddressAnywhere(final CapturedOutput output) throws Exception {
        // GIVEN: accepted, rejected, refused and rate-limited tracking requests, and one other request
        final List<Integer> statuses = new ArrayList<>(List.of(
                track(batch(), IPV4),
                track(batch(), IPV6),
                track("{\"events\":[{\"name\":\"bad name\"}]}", IPV4),
                track("not json", IPV6),
                send("POST", "/t/v1/events?key=om_pk_unknown", batch(), IPV4),
                send("OPTIONS", "/t/v1/events", "", IPV4)));
        for (int i = 0; i < 3; i++) {
            statuses.add(track(batch(), LIMITED));
        }
        final int health = send("GET", "/actuator/health", "", IPV4);
        catalogue.flush();

        // THEN: the addresses were read (the third request of LIMITED is limited) ...
        assertThat(statuses).as("statuses").startsWith(202, 202).endsWith(202, 202, 429);
        assertThat(health).isEqualTo(200);

        // ... and kept nowhere
        final JdbcTemplate clickHouseJdbc = new JdbcTemplate(clickHouse);
        clickHouseJdbc.execute("SYSTEM FLUSH LOGS");
        for (final String address : ADDRESSES) {
            // Sent in hex, so the searches themselves do not put the address into the query log.
            final String hex = HexFormat.of().formatHex(address.getBytes(StandardCharsets.US_ASCII));
            assertThat(clickHouseJdbc.queryForObject("SELECT count() FROM system.query_log "
                    + "WHERE positionCaseInsensitive(query, unhex(?)) > 0", Long.class, hex))
                    .as("ClickHouse query log, %s", address).isZero();
            for (final String table : clickHouseJdbc.queryForList(
                    "SELECT name FROM system.tables WHERE database = currentDatabase() AND NOT is_temporary",
                    String.class)) {
                assertThat(clickHouseJdbc.queryForObject("SELECT count() FROM `" + table
                        + "` WHERE positionCaseInsensitive(formatRow('TabSeparated', *), unhex(?)) > 0", Long.class,
                        hex)).as("ClickHouse table %s, %s", table, address).isZero();
            }
        }
        final String dump = POSTGRES.execInContainer("pg_dump", "-U", POSTGRES.getUsername(),
                POSTGRES.getDatabaseName()).getStdout();
        assertThat(dump).as("PostgreSQL dump").contains("signup");
        final String accessLog;
        try (Stream<Path> files = Files.list(ACCESS_LOG)) {
            accessLog = String.join("\n", files.map(PrivacyIntegrationTests::read).toList());
        }
        for (final String address : ADDRESSES) {
            assertThat(dump).as("PostgreSQL dump").doesNotContainIgnoringCase(address);
            assertThat(POSTGRES.getLogs()).as("PostgreSQL log").doesNotContainIgnoringCase(address);
            assertThat(CLICKHOUSE.getLogs()).as("ClickHouse log").doesNotContainIgnoringCase(address);
            assertThat(output.getAll()).as("application log").doesNotContainIgnoringCase(address);
            assertThat(accessLog).as("access log").doesNotContainIgnoringCase(address);
        }
        assertThat(accessLog).as("access log").contains("/actuator/health")
                .doesNotContain("/t/", "127.0.0.1", "0:0:0:0:0:0:0:1");
    }

    private static String read(final Path file) {
        try {
            return Files.readString(file);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}

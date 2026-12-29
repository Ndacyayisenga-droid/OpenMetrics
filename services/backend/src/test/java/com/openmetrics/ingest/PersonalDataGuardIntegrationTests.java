package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The personal-data guard (docs/ARCHITECTURE.md feature D11) over HTTP, with the site's guard in PostgreSQL and the
 * events and diagnostics in ClickHouse.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class PersonalDataGuardIntegrationTests extends AbstractIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    @ClickHouse
    private DataSource clickHouse;

    private TestSite site;

    @BeforeEach
    void createSite() {
        site = TestSite.create(jdbc, "shop.example.com");
    }

    @AfterEach
    void deleteSite() {
        site.delete(jdbc);
    }

    private HttpResponse<String> send(final String... events) throws IOException, InterruptedException {
        return HTTP.send(HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/t/v1/events?key=" + site.key()))
                .POST(BodyPublishers.ofString("{\"events\":[" + String.join(",", events) + "]}"))
                .header("Content-Type", "text/plain")
                .header("Origin", "https://shop.example.com")
                .build(), BodyHandlers.ofString());
    }

    private static UUID eventId() {
        final String random = UUID.randomUUID().toString();
        return UUID.fromString("0193b9e2-6c1d-7" + random.substring(15, 18) + "-a" + random.substring(20));
    }

    private static String signup(final UUID id, final String properties) {
        return "{\"event_id\":\"" + id + "\",\"name\":\"signup\",\"properties\":" + properties + "}";
    }

    /** The diagnostics payloads of the site, read until {@code count} are there, for at most ten seconds. */
    private List<String> payloads(final int count) throws InterruptedException {
        final Instant deadline = Instant.now().plus(Duration.ofSeconds(10));
        while (true) {
            final List<String> payloads = new JdbcTemplate(clickHouse).queryForList(
                    "SELECT payload FROM ingest_diagnostics WHERE site_id = toUUID(?)", String.class,
                    site.site().toString());
            if (payloads.size() >= count || Instant.now().isAfter(deadline)) {
                return payloads;
            }
            Thread.sleep(200);
        }
    }

    @Test
    void shouldStoreAndWarnByDefault() throws Exception {
        // GIVEN
        final UUID id = eventId();

        // WHEN
        final HttpResponse<String> response = send(signup(id,
                "{\"plan\":\"pro\",\"contact\":{\"email\":\"ada@example.com\",\"phone\":\"+49 30 1234567\"}}"));

        // THEN
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        assertThat(response.body()).as("the values are not echoed").doesNotContain("ada@example.com")
                .doesNotContain("1234567");
        final JsonNode warnings = JSON.readTree(response.body()).get("warnings");
        assertThat(warnings.valueStream().map(warning -> warning.get("code").asString() + " "
                + warning.get("pointer").asString() + " " + warning.get("detail").asString())).containsExactly(
                        "personal_data_suspected /events/0/properties/contact/email The value of contact.email looks "
                                + "like an email address.",
                        "personal_data_suspected /events/0/properties/contact/phone The value of contact.phone looks "
                                + "like a phone number.");
        assertThat(new JdbcTemplate(clickHouse).queryForObject(
                "SELECT toString(validation_status) FROM events WHERE site_id = toUUID(?) AND event_id = toUUID(?)",
                String.class, site.site().toString(), id.toString())).isEqualTo("warned");
        assertThat(payloads(2)).hasSize(2).allSatisfy(payload -> assertThat(payload)
                .doesNotContain("ada@example.com").doesNotContain("1234567").contains("[redacted]")
                .contains("\"plan\":\"pro\""));
    }

    @Test
    void shouldRejectInBlockMode() throws Exception {
        // GIVEN
        jdbc.update("UPDATE sites SET personal_data_guard = 'block' WHERE id = ?", site.site());
        final UUID kept = eventId();

        // WHEN
        final HttpResponse<String> response = send(signup(eventId(), "{\"iban\":\"DE89 3704 0044 0532 0130 00\"}"),
                signup(kept, "{\"plan\":\"pro\"}"));

        // THEN
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        final JsonNode rejected = JSON.readTree(response.body()).get("rejected");
        assertThat(rejected).hasSize(1);
        assertThat(rejected.get(0).get("code").asString()).isEqualTo("personal_data_blocked");
        assertThat(rejected.get(0).get("pointer").asString()).isEqualTo("/events/0/properties/iban");
        assertThat(rejected.get(0).get("detail").asString())
                .isEqualTo("The value of iban looks like an IBAN. The site blocks such events.");
        assertThat(new JdbcTemplate(clickHouse).queryForList(
                "SELECT toString(event_id) FROM events WHERE site_id = toUUID(?)", String.class,
                site.site().toString())).containsExactly(kept.toString());
        assertThat(payloads(1)).singleElement().asString().doesNotContain("3704").contains("[redacted]");
    }

    @Test
    void shouldWarnAboutPersonalDataInThePathUtmValuesAndReferrer() throws Exception {
        // GIVEN
        final UUID id = eventId();

        // WHEN
        final HttpResponse<String> response = send("{\"event_id\":\"" + id + "\",\"name\":\"pageview\","
                + "\"url\":\"https://shop.example.com/u/ada@example.com?utm_term=ada%40example.com\","
                + "\"referrer\":\"https://mail.example.org/read/4111-1111-1111-1111\"}");

        // THEN the event is stored with a warning per part, each pointing at its member
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        final JsonNode warnings = JSON.readTree(response.body()).get("warnings");
        assertThat(warnings).as("warnings").hasSize(3);
        assertThat(warnings.get(0).get("code").asString()).isEqualTo("personal_data_suspected");
        assertThat(warnings.get(0).get("pointer").asString()).isEqualTo("/events/0/url");
        assertThat(warnings.get(0).get("detail").asString()).isEqualTo("The path of url looks like an email address.");
        assertThat(warnings.get(1).get("detail").asString())
                .isEqualTo("The utm_term of url looks like an email address.");
        assertThat(warnings.get(2).get("pointer").asString()).isEqualTo("/events/0/referrer");
        assertThat(warnings.get(2).get("detail").asString())
                .isEqualTo("The path of referrer looks like a payment card number.");
        assertThat(payloads(3)).as("one diagnostic per warning, redacted").hasSize(3)
                .allSatisfy(payload -> assertThat(payload).doesNotContain("ada@").doesNotContain("4111")
                        .contains("[redacted]"));
    }

    @Test
    void shouldRejectPersonalDataInThePathInBlockMode() throws Exception {
        // GIVEN
        jdbc.update("UPDATE sites SET personal_data_guard = 'block' WHERE id = ?", site.site());

        // WHEN
        final HttpResponse<String> response = send("{\"event_id\":\"" + eventId() + "\",\"name\":\"pageview\","
                + "\"url\":\"https://shop.example.com/reset/ada@example.com\"}");

        // THEN the request's only event is rejected
        assertThat(response.statusCode()).as(response.body()).isEqualTo(422);
        final JsonNode rejected = JSON.readTree(response.body()).get("rejected");
        assertThat(rejected).hasSize(1);
        assertThat(rejected.get(0).get("code").asString()).isEqualTo("personal_data_blocked");
        assertThat(rejected.get(0).get("pointer").asString()).isEqualTo("/events/0/url");
        assertThat(rejected.get(0).get("detail").asString())
                .isEqualTo("The path of url looks like an email address. The site blocks such events.");
        assertThat(new JdbcTemplate(clickHouse).queryForObject("SELECT count() FROM events WHERE site_id = toUUID(?)",
                Long.class, site.site().toString())).as("stored events").isZero();
    }
}

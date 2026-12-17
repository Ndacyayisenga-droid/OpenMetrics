package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.openmetrics.AbstractIntegrationTest;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The observed-properties catalogue over HTTP (docs/ARCHITECTURE.md section 7.2): stored events fill
 * {@code observed_event_names} and {@code observed_properties} with the right types, a later flush moves only the
 * last seen time, and the per-site limits refuse new names and paths while known ones still pass.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
class CatalogueIntegrationTests extends AbstractIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObservedProperties catalogue;

    private TestSite site;

    private UUID environment;

    @BeforeEach
    void createSite() {
        site = TestSite.create(jdbc, "shop.example.com");
        environment = jdbc.queryForObject("SELECT id FROM environments WHERE site_id = ?", UUID.class, site.site());
    }

    @AfterEach
    void deleteSite() {
        site.delete(jdbc);
    }

    private JsonNode send(final String... events) throws IOException, InterruptedException {
        final HttpResponse<String> response = HTTP.send(HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/t/v1/events?key=" + site.key()))
                .POST(BodyPublishers.ofString("{\"events\":[" + String.join(",", events) + "]}"))
                .header("Content-Type", "text/plain")
                .header("Origin", "https://shop.example.com")
                .build(), BodyHandlers.ofString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        return JSON.readTree(response.body());
    }

    private static String event(final String name, final String properties) {
        // A UUIDv7 as the tracker sends it.
        final String random = UUID.randomUUID().toString();
        return "{\"event_id\":\"0193b9e2-6c1d-7" + random.substring(15, 18) + "-a" + random.substring(20)
                + "\",\"name\":\"" + name
                + "\",\"url\":\"https://shop.example.com/\",\"properties\":" + properties + "}";
    }

    private List<String> rejectedCodes(final JsonNode answer) {
        return answer.path("rejected").valueStream().map(issue -> issue.get("code").asString()).toList();
    }

    @Test
    void shouldFillTheCatalogueWithTheTypeOfEveryPath() throws Exception {
        // WHEN
        send(event("checkout", """
                {"plan":"pro","seats":3,"price":9.5,"trial":false,"coupon":null,
                 "cart":{"items":["a","b"],"counts":[1,2],"weights":[1,2.5],"flags":[true]},"tags":[]}"""),
                event("pageview", "{}"));
        catalogue.flush();

        // THEN
        assertThat(jdbc.queryForList("SELECT event_name FROM observed_event_names WHERE environment_id = ?",
                String.class, environment)).containsExactlyInAnyOrder("checkout", "pageview");
        assertThat(jdbc.query("SELECT event_name, path, type FROM observed_properties WHERE environment_id = ?",
                (row, number) -> tuple(row.getString(1), row.getString(2), row.getString(3)), environment))
                .containsExactlyInAnyOrder(
                        tuple("checkout", "plan", "string"),
                        tuple("checkout", "seats", "integer"),
                        tuple("checkout", "price", "decimal"),
                        tuple("checkout", "trial", "boolean"),
                        tuple("checkout", "coupon", "null"),
                        tuple("checkout", "cart.items", "string[]"),
                        tuple("checkout", "cart.counts", "integer[]"),
                        tuple("checkout", "cart.weights", "decimal[]"),
                        tuple("checkout", "cart.flags", "boolean[]"),
                        tuple("checkout", "tags", "string[]"));
    }

    @Test
    void shouldKeepTheFirstAndMoveTheLastSeenTime() throws Exception {
        // GIVEN
        send(event("signup", "{\"plan\":\"pro\"}"));
        catalogue.flush();
        final List<Timestamp> before = seen();

        // WHEN
        Thread.sleep(20);
        send(event("signup", "{\"plan\":\"team\"}"));
        catalogue.flush();

        // THEN
        final List<Timestamp> after = seen();
        assertThat(after.get(0)).as("first seen").isEqualTo(before.get(0));
        assertThat(after.get(1)).as("last seen").isAfter(before.get(1));
        assertThat(after.get(2)).as("property first seen").isEqualTo(before.get(2));
        assertThat(after.get(3)).as("property last seen").isAfter(before.get(3));
    }

    private List<Timestamp> seen() {
        return jdbc.queryForObject("""
                SELECT n.first_seen_at, n.last_seen_at, p.first_seen_at, p.last_seen_at
                FROM observed_event_names n JOIN observed_properties p USING (environment_id, event_name)
                WHERE n.environment_id = ?""", (row, number) -> List.of(row.getTimestamp(1), row.getTimestamp(2),
                row.getTimestamp(3), row.getTimestamp(4)), environment);
    }

    @Test
    void shouldRefuseANewEventNameBeyondTheLimitAndAcceptKnownOnes() throws Exception {
        // GIVEN: the site already has the maximum of event names
        jdbc.batchUpdate("INSERT INTO observed_event_names (environment_id, event_name) VALUES (?, ?)",
                IntStream.range(0, ObservedProperties.MAX_EVENT_NAMES)
                        .mapToObj(i -> new Object[] {environment, "name_" + i}).toList());

        // WHEN
        final JsonNode answer = send(event("name_7", "{}"), event("brand_new", "{}"));

        // THEN
        assertThat(answer.get("accepted").asInt()).isEqualTo(1);
        assertThat(rejectedCodes(answer)).containsExactly("event_name_limit");
        assertThat(answer.at("/rejected/0/pointer").asString()).isEqualTo("/events/1/name");
    }

    @Test
    void shouldRefuseNewPropertyPathsBeyondTheLimitAndAcceptKnownOnes() throws Exception {
        // GIVEN: the site already has the maximum of property paths
        jdbc.batchUpdate("INSERT INTO observed_properties (environment_id, event_name, path, type) "
                + "VALUES (?, 'checkout', ?, 'string')", IntStream.range(0, ObservedProperties.MAX_PROPERTY_PATHS)
                .mapToObj(i -> new Object[] {environment, "path_" + i}).toList());

        // WHEN
        final JsonNode answer = send(event("checkout", "{\"path_1\":\"a\"}"),
                event("checkout", "{\"path_2\":\"a\",\"brand_new\":1}"));

        // THEN
        assertThat(answer.get("accepted").asInt()).isEqualTo(1);
        assertThat(rejectedCodes(answer)).containsExactly("property_limit_site");
        assertThat(answer.at("/rejected/0/pointer").asString()).isEqualTo("/events/1/properties");
    }

    @Test
    void shouldSkipEnvironmentsDeletedBeforeTheFlush(final CapturedOutput output) throws Exception {
        // GIVEN
        send(event("signup", "{\"plan\":\"pro\"}"));

        // WHEN
        site.delete(jdbc);
        catalogue.flush();
        site = TestSite.create(jdbc, "shop.example.com");

        // THEN: written nowhere, and nothing kept to retry
        assertThat(jdbc.queryForObject("SELECT count(*) FROM observed_event_names WHERE environment_id = ?",
                Long.class, environment)).isZero();
        assertThat(output).doesNotContain("could not be written");
    }
}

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
import java.sql.ResultSet;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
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
 * Schema validation in ingest (docs/ARCHITECTURE.md feature D3) over HTTP, with the schemas and the environment's
 * validation mode in PostgreSQL and the events in ClickHouse: the {@code 202} body, the {@code 422} when every event
 * breaks its schema, and the stored {@code validation_status}. Keys and schemas are cached for one second here.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = "openmetrics.ingest.key-cache-ttl=1s")
class SchemaValidationIntegrationTests extends AbstractIntegrationTest {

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
        // signup: version 1 without properties, version 2 with a required plan of two values and a decimal total
        schema("signup", 1);
        final UUID latest = schema("signup", 2);
        property(latest, "plan", "string", true, "[\"pro\", \"free\"]");
        property(latest, "cart.total", "decimal", false, "[1.50, 2]");
    }

    @AfterEach
    void deleteSite() {
        site.delete(jdbc);
    }

    private UUID schema(final String name, final int version) {
        return jdbc.queryForObject("INSERT INTO event_definitions (site_id, event_name, version) VALUES (?, ?, ?) "
                + "RETURNING id", UUID.class, site.site(), name, version);
    }

    private void property(final UUID definition, final String path, final String type, final boolean required,
            final @Nullable String allowedValues) {
        jdbc.update("INSERT INTO event_property_definitions (definition_id, path, type, required, allowed_values) "
                + "VALUES (?, ?, ?, ?, ?::jsonb)", definition, path, type, required, allowedValues);
    }

    private void mode(final String mode) {
        jdbc.update("UPDATE environments SET validation_mode = ? WHERE site_id = ?", mode, site.site());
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

    private static String event(final UUID id, final String name, final String members) {
        return "{\"event_id\":\"" + id + "\",\"name\":\"" + name + "\"" + (members.isEmpty() ? "" : "," + members)
                + "}";
    }

    /** The stored {@code validation_status} by event ID. */
    private Map<UUID, String> stored() {
        final Map<UUID, String> statuses = new HashMap<>();
        new JdbcTemplate(clickHouse).query(
                "SELECT toString(event_id), toString(validation_status) FROM events WHERE site_id = ?",
                (ResultSet row) -> {
                    statuses.put(UUID.fromString(row.getString(1)), row.getString(2));
                }, site.site().toString());
        return statuses;
    }

    @Test
    void shouldStoreEveryEventUncheckedWhenTheModeIsOff() throws Exception {
        // GIVEN: the default mode
        final UUID broken = eventId();

        // WHEN
        final HttpResponse<String> response = send(event(broken, "signup", "\"properties\":{\"plan\":1}"));

        // THEN
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        assertThat(JSON.readTree(response.body()).get("warnings")).isEmpty();
        assertThat(stored()).containsExactlyEntriesOf(Map.of(broken, "unvalidated"));
    }

    @Test
    void shouldStoreAndWarnEventsThatBreakTheirSchemaInWarnMode() throws Exception {
        // GIVEN
        mode("warn");
        final UUID matching = eventId();
        final UUID broken = eventId();
        final UUID unknown = eventId();
        final UUID olderVersion = eventId();

        // WHEN
        final HttpResponse<String> response = send(
                event(matching, "signup", "\"properties\":{\"plan\":\"pro\",\"cart\":{\"total\":1.5}}"),
                event(broken, "signup", "\"properties\":{\"plan\":\"pro\",\"cart\":{\"total\":1.25}}"),
                event(unknown, "checkout", ""),
                event(olderVersion, "signup", "\"schema_version\":1"));

        // THEN
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        final JsonNode body = JSON.readTree(response.body());
        assertThat(body.get("accepted").asInt()).isEqualTo(4);
        assertThat(body.get("rejected")).isEmpty();
        assertThat(body.get("warnings")).hasSize(1);
        assertThat(body.get("warnings").get(0).get("index").asInt()).isEqualTo(1);
        assertThat(body.get("warnings").get(0).get("code").asString()).isEqualTo("schema_warning");
        assertThat(body.get("warnings").get(0).get("pointer").asString()).isEqualTo("/events/1/properties/cart/total");
        assertThat(stored()).containsExactlyInAnyOrderEntriesOf(Map.of(matching, "valid", broken, "warned",
                unknown, "unvalidated", olderVersion, "valid"));
    }

    @Test
    void shouldRejectEventsThatBreakTheirSchemaOrHaveNoneInEnforceMode() throws Exception {
        // GIVEN
        mode("enforce");
        final UUID matching = eventId();
        final UUID pageview = eventId();

        // WHEN
        final HttpResponse<String> response = send(
                event(matching, "signup", "\"properties\":{\"plan\":\"free\"}"),
                event(eventId(), "signup", "\"properties\":{\"plan\":\"enterprise\"}"),
                event(eventId(), "checkout", ""),
                event(pageview, "pageview", "\"url\":\"https://shop.example.com/\""),
                event(eventId(), "signup", "\"schema_version\":3,\"properties\":{\"plan\":\"pro\"}"));

        // THEN
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        final JsonNode body = JSON.readTree(response.body());
        assertThat(body.get("accepted").asInt()).isEqualTo(2);
        assertThat(body.get("rejected")).hasSize(3);
        assertThat(body.get("rejected").valueStream().map(issue -> issue.get("index").asInt() + " "
                + issue.get("code").asString() + " " + issue.get("pointer").asString()))
                .containsExactly("1 schema_violation /events/1/properties/plan", "2 unknown_event /events/2/name",
                        "4 schema_violation /events/4/schema_version");
        assertThat(stored()).containsExactlyInAnyOrderEntriesOf(Map.of(matching, "valid", pageview, "unvalidated"));
    }

    @Test
    void shouldAnswer422WhenEveryEventBreaksItsSchemaInEnforceMode() throws Exception {
        // GIVEN
        mode("enforce");

        // WHEN
        final HttpResponse<String> response = send(event(eventId(), "signup", ""));

        // THEN
        assertThat(response.statusCode()).as(response.body()).isEqualTo(422);
        final JsonNode problem = JSON.readTree(response.body());
        assertThat(problem.get("code").asString()).isEqualTo("events_rejected");
        assertThat(problem.get("rejected").get(0).get("code").asString()).isEqualTo("schema_violation");
        assertThat(stored()).isEmpty();
    }

    @Test
    void shouldApplyANewModeAndSchemaWithinTheCacheLifetime() throws Exception {
        // GIVEN: enforce mode has been read and cached, and checkout has no schema
        mode("enforce");
        assertThat(send(event(eventId(), "checkout", "")).statusCode()).isEqualTo(422);

        // WHEN: checkout gets a schema, then the mode goes back to off
        schema("checkout", 1);
        Thread.sleep(1_500);
        final HttpResponse<String> withSchema = send(event(eventId(), "checkout", ""));
        mode("off");
        Thread.sleep(1_500);
        final HttpResponse<String> off = send(event(eventId(), "signup", ""));

        // THEN
        assertThat(withSchema.statusCode()).as(withSchema.body()).isEqualTo(202);
        assertThat(off.statusCode()).as(off.body()).isEqualTo(202);
    }
}

package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class DiagnosticTests {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final EventIssueDTO ISSUE = new EventIssueDTO(2, "0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e",
            "schema_violation", "/events/2/properties/plan", "The property plan is required by schema version 1.");

    private static Diagnostic of(final String event) {
        return Diagnostic.of(true, ISSUE, JSON.readTree(event));
    }

    @Test
    void shouldKeepTheReasonTheNameAndTheEventAsSent() {
        // WHEN
        final Diagnostic diagnostic = Diagnostic.of(false, ISSUE,
                JSON.readTree("{\"event_id\":\"not-a-uuid\",\"name\":\"signup\",\"properties\":{\"plan\":\"pro\"}}"));

        // THEN
        assertThat(diagnostic.rejected()).isFalse();
        assertThat(diagnostic.issue()).isEqualTo(ISSUE);
        assertThat(diagnostic.eventId()).as("as sent, even if not a UUID").isEqualTo("not-a-uuid");
        assertThat(diagnostic.eventName()).isEqualTo("signup");
        assertThat(diagnostic.payload()).isEqualTo("{\"event_id\":\"not-a-uuid\",\"name\":\"signup\",\"properties\":{\"plan\":\"pro\"}}");
    }

    @ParameterizedTest
    @CsvSource({
        "https://shop.example.com/signup?coupon=WINTER26#step-2,       https://shop.example.com/signup",
        "https://shop.example.com/signup#token=abc,                    https://shop.example.com/signup",
        "https://shop.example.com/a#b?c,                               https://shop.example.com/a",
        "https://shop.example.com/plain,                               https://shop.example.com/plain"
    })
    void shouldRemoveTheQueryAndFragmentOfUrlAndReferrer(final String url, final String kept) {
        // WHEN
        final JsonNode payload = JSON.readTree(of("{\"name\":\"pageview\",\"url\":\"" + url + "\",\"referrer\":\"" + url
                + "\",\"properties\":{\"url\":\"" + url + "\"}}").payload());

        // THEN
        assertThat(payload.get("url").asString()).isEqualTo(kept);
        assertThat(payload.get("referrer").asString()).isEqualTo(kept);
        assertThat(payload.get("properties").get("url").asString()).as("a property is kept as sent").isEqualTo(url);
    }

    @Test
    void shouldRedactEveryStringThatLooksLikePersonalData() {
        // WHEN
        final JsonNode payload = JSON.readTree(of("{\"name\":\"signup\",\"url\":\"https://shop.example.com/users/"
                + "ada@example.com?x=1\",\"properties\":{\"plan\":\"pro\",\"contact\":{\"phone\":\"+49 30 1234567\"},"
                + "\"cards\":[\"none\",\"4111 1111 1111 1111\"],\"count\":4111111111111111}}").payload());

        // THEN
        assertThat(payload.get("url").asString()).isEqualTo("[redacted]");
        assertThat(payload.get("properties").get("plan").asString()).isEqualTo("pro");
        assertThat(payload.get("properties").get("contact").get("phone").asString()).isEqualTo("[redacted]");
        assertThat(payload.get("properties").get("cards").get(0).asString()).isEqualTo("none");
        assertThat(payload.get("properties").get("cards").get(1).asString()).isEqualTo("[redacted]");
        assertThat(payload.get("properties").get("count").asLong()).as("numbers are kept").isEqualTo(4111111111111111L);
        assertThat(payload.get("name").asString()).isEqualTo("signup");
    }

    @Test
    void shouldCutThePayloadAndTheName() {
        // GIVEN
        final String name = "n".repeat(200);

        // WHEN
        final Diagnostic diagnostic = of("{\"name\":\"" + name + "\",\"properties\":{\"text\":\"" + "x".repeat(3_000)
                + "\"}}");

        // THEN
        assertThat(diagnostic.payload()).hasSize(Diagnostic.MAX_PAYLOAD_LENGTH).startsWith("{\"name\":\"nnn");
        assertThat(diagnostic.eventName()).isEqualTo("n".repeat(Diagnostic.MAX_NAME_LENGTH));
    }

    @Test
    void shouldNotSplitACharacterWhenCutting() {
        // GIVEN: 1,020 ASCII characters, then characters outside the Basic Multilingual Plane (two chars each)
        final String text = "a".repeat(1_020) + "😀".repeat(10);

        // WHEN
        final String cut = Diagnostic.cut(text, 1_024);

        // THEN
        assertThat(cut).isEqualTo("a".repeat(1_020) + "😀".repeat(4));
    }

    @Test
    void shouldKeepEventsThatAreNotObjects() {
        // WHEN
        final Diagnostic diagnostic = of("[1,2]");

        // THEN
        assertThat(diagnostic.eventName()).isNull();
        assertThat(diagnostic.payload()).isEqualTo("[1,2]");
    }

    @Test
    void shouldLeaveOutANameOrEventIdThatIsNotAString() {
        // WHEN
        final Diagnostic diagnostic = of("{\"name\":42,\"event_id\":[1]}");

        // THEN
        assertThat(diagnostic.eventName()).isNull();
        assertThat(diagnostic.eventId()).isNull();
    }

    @Test
    void shouldCutALongEventId() {
        // WHEN / THEN
        assertThat(of("{\"event_id\":\"" + "e".repeat(100) + "\"}").eventId()).hasSize(Diagnostic.MAX_EVENT_ID_LENGTH);
    }

    @Test
    void shouldLeaveOutTheEndUserContextOfServerEvents() {
        // WHEN
        final Diagnostic diagnostic = of("{\"name\":\"signup\",\"context\":{\"ip\":\"81.2.69.142\","
                + "\"user_agent\":\"Mozilla/5.0\"},\"properties\":{\"plan\":\"pro\"}}");

        // THEN
        assertThat(diagnostic.payload()).isEqualTo("{\"name\":\"signup\",\"properties\":{\"plan\":\"pro\"}}");
    }
}

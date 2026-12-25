package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.json.JsonMapper;

/** Protocol validation of single events ({@link EventValidator}, docs/ARCHITECTURE.md sections 7.1 and 7.2). */
class EventValidatorTests {

    private static final ObjectReader JSON = EventValidator.reader(JsonMapper.builder().build());

    private static final Path EXAMPLES = Path.of("../../contracts/examples/tracking");

    private static final Instant RECEIVED_AT = Instant.parse("2026-12-16T10:00:00Z");

    private static final String ID = "0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e";

    /** An event with the given members after event_id and name, as JSON text. */
    private static String event(final String members) {
        return "{\"event_id\":\"" + ID + "\",\"name\":\"signup\"" + (members.isEmpty() ? "" : "," + members) + "}";
    }

    /** An event with the given properties object, as JSON text. */
    private static String withProperties(final String properties) {
        return event("\"properties\":" + properties);
    }

    private static EventValidator.Result validate(final String event) {
        return EventValidator.validate(JSON.readTree(event), 0, RECEIVED_AT);
    }

    private static ValidatedEvent accepted(final String event) {
        final EventValidator.Result result = validate(event);
        assertThat(result).as("result of %s", event).isInstanceOf(EventValidator.Result.Accepted.class);
        return ((EventValidator.Result.Accepted) result).event();
    }

    private static EventIssueDTO rejected(final String event) {
        final EventValidator.Result result = validate(event);
        assertThat(result).as("result of %s", abbreviated(event)).isInstanceOf(EventValidator.Result.Rejected.class);
        return ((EventValidator.Result.Rejected) result).issue();
    }

    private static String abbreviated(final String text) {
        return text.length() > 200 ? text.substring(0, 200) + "…" : text;
    }

    private static String repeat(final String format, final int count) {
        return String.join(",", Stream.iterate(0, i -> i + 1).limit(count).map(format::formatted).toList());
    }

    @Nested
    class ContractExamples {

        static Stream<Path> valid() throws IOException {
            return list("valid");
        }

        /** The invalid examples whose code is an event-level code; the others are refused for the whole request. */
        static Stream<Path> invalidEvents() throws IOException {
            return list("invalid").filter(file -> !file.getFileName().toString().matches(
                    "^(invalid_request|batch_too_large)--.*"));
        }

        private static Stream<Path> list(final String folder) throws IOException {
            try (Stream<Path> files = Files.list(EXAMPLES.resolve(folder))) {
                return files.filter(file -> file.toString().endsWith(".json")).sorted().toList().stream();
            }
        }

        @ParameterizedTest
        @MethodSource("valid")
        void shouldAcceptEveryEventOfAValidExample(final Path file) throws IOException {
            // GIVEN
            final JsonNode events = JSON.readTree(Files.readString(file)).get("events");

            // WHEN / THEN
            for (int index = 0; index < events.size(); index++) {
                assertThat(EventValidator.validate(events.get(index), index, RECEIVED_AT))
                        .as("event %d of %s", index, file.getFileName())
                        .isInstanceOf(EventValidator.Result.Accepted.class);
            }
        }

        @ParameterizedTest
        @MethodSource("invalidEvents")
        void shouldRejectAnInvalidExampleWithTheCodeOfItsFileName(final Path file) throws IOException {
            // GIVEN
            final String code = file.getFileName().toString().split("--")[0];
            final JsonNode events = JSON.readTree(Files.readString(file)).get("events");

            // WHEN
            final List<String> codes = Stream.iterate(0, i -> i + 1).limit(events.size())
                    .map(index -> EventValidator.validate(events.get(index), index, RECEIVED_AT))
                    .filter(EventValidator.Result.Rejected.class::isInstance)
                    .map(result -> ((EventValidator.Result.Rejected) result).issue().code())
                    .toList();

            // THEN
            assertThat(codes).as("codes of the rejected events of %s", file.getFileName()).containsOnly(code)
                    .isNotEmpty();
        }
    }

    @Nested
    class EventMembers {

        @Test
        void shouldAcceptAMinimalEventWithNoProperties() {
            // WHEN
            final ValidatedEvent event = accepted(event(""));

            // THEN
            assertThat(event.eventId()).as("event_id").isEqualTo(UUID.fromString(ID));
            assertThat(event.name()).as("name").isEqualTo("signup");
            assertThat(event.properties().size()).as("properties").isZero();
            assertThat(event.warned()).as("warned").isFalse();
        }

        @Test
        void shouldUseTheReceiveTimeInsteadOfTheBrowsersTimestamp() {
            // WHEN
            final ValidatedEvent event = accepted(event("\"timestamp\":\"2020-01-01T00:00:00Z\""));

            // THEN
            assertThat(event.timestamp()).as("timestamp").isEqualTo(RECEIVED_AT);
            assertThat(event.receivedAt()).as("received_at").isEqualTo(RECEIVED_AT);
        }

        @ParameterizedTest
        @ValueSource(strings = {"2026-12-16T10:15:30Z", "2026-12-16t10:15:30.123z", "2026-12-16T10:15:30+01:00"})
        void shouldAcceptRfc3339Timestamps(final String timestamp) {
            accepted(event("\"timestamp\":\"" + timestamp + "\""));
        }

        @ParameterizedTest
        @ValueSource(strings = {"\"2026-12-16T10:15:30\"", "\"2026-12-16\"", "\"yesterday\"", "1765880130"})
        void shouldRejectTimestampsWithoutTimeZoneOrNotText(final String timestamp) {
            assertThat(rejected(event("\"timestamp\":" + timestamp)).code()).isEqualTo("invalid_event");
        }

        @Test
        void shouldKeepUrlReferrerAndSchemaVersion() {
            // WHEN
            final ValidatedEvent event = accepted(event("""
                    "url":"https://shop.example.com/a?q={x}|y","referrer":"android-app://com.example/",\
                    "schema_version":3"""));

            // THEN
            assertThat(event.url()).as("url").isEqualTo("https://shop.example.com/a?q={x}|y");
            assertThat(event.referrer()).as("referrer").isEqualTo("android-app://com.example/");
            assertThat(event.schemaVersion()).as("schema_version").isEqualTo(3);
        }

        @ParameterizedTest
        @ValueSource(strings = {"\"ftp://shop.example.com/\"", "\"/relative\"", "\"https://\"",
            "\"https://shop.example.com/a b\"", "42"})
        void shouldRejectUrlsThatAreNotAbsoluteHttp(final String url) {
            assertThat(rejected(event("\"url\":" + url)).code()).isEqualTo("invalid_event");
        }

        @ParameterizedTest
        @ValueSource(strings = {"\"\"", "\"no-scheme\"", "\"https://a b\""})
        void shouldRejectReferrersThatAreNotAbsoluteUrls(final String referrer) {
            assertThat(rejected(event("\"referrer\":" + referrer)).code()).isEqualTo("invalid_event");
        }

        @ParameterizedTest
        @ValueSource(strings = {"0", "2147483648", "1.5", "\"3\""})
        void shouldRejectSchemaVersionsOutOfRange(final String version) {
            assertThat(rejected(event("\"schema_version\":" + version)).code()).isEqualTo("invalid_event");
        }

        @Test
        void shouldRejectAnEventThatIsNotAnObject() {
            assertThat(rejected("\"signup\"").code()).isEqualTo("invalid_event");
        }

        @Test
        void shouldRejectUnknownMembersWithTheirPointer() {
            // WHEN
            final EventIssueDTO issue = rejected(event("\"environment\":\"staging\""));

            // THEN
            assertThat(issue.code()).as("code").isEqualTo("invalid_event");
            assertThat(issue.pointer()).as("pointer").isEqualTo("/events/0/environment");
            assertThat(issue.eventId()).as("event_id").isEqualTo(ID);
        }

        @Test
        void shouldAcceptAValidServerContextAndIgnoreIt() {
            accepted(event("\"context\":{\"ip\":\"2001:db8::1\",\"user_agent\":\"Mozilla/5.0\"}"));
            accepted(event("\"context\":{\"ip\":\"192.0.2.1\"}"));
        }

        @ParameterizedTest
        @ValueSource(strings = {"{\"ip\":\"example.com\"}", "{\"ip\":\"1.2.3\"}", "{\"ip\":\"256.0.0.1\"}",
            "{\"ip\":\"::g\"}", "{\"user_agent\":\"\"}", "{\"other\":1}", "[]"})
        void shouldRejectAnInvalidContext(final String context) {
            assertThat(rejected(event("\"context\":" + context)).code()).isEqualTo("invalid_event");
        }
    }

    @Nested
    class IdAndName {

        @Test
        void shouldRejectAMissingEventIdAsInvalidEvent() {
            assertThat(rejected("{\"name\":\"signup\"}").code()).isEqualTo("invalid_event");
        }

        @ParameterizedTest
        @ValueSource(strings = {"\"6f1c2b3a-4d5e-4f60-8a1b-2c3d4e5f6a7b\"", "\"not-a-uuid\"", "42"})
        void shouldRejectEventIdsThatAreNotUuidV7(final String id) {
            // WHEN
            final EventIssueDTO issue = rejected("{\"event_id\":" + id + ",\"name\":\"signup\"}");

            // THEN
            assertThat(issue.code()).as("code").isEqualTo("invalid_event_id");
            assertThat(issue.pointer()).as("pointer").isEqualTo("/events/0/event_id");
        }

        @Test
        void shouldRepeatAUuidOfAnotherVersionButNoOtherEventId() {
            assertThat(rejected("{\"event_id\":\"6f1c2b3a-4d5e-4f60-8a1b-2c3d4e5f6a7b\",\"name\":\"x\"}").eventId())
                    .as("event_id of a UUIDv4").isEqualTo("6f1c2b3a-4d5e-4f60-8a1b-2c3d4e5f6a7b");
            assertThat(rejected("{\"event_id\":\"nope\",\"name\":\"x\"}").eventId()).as("event_id of a non-UUID")
                    .isNull();
        }

        @Test
        void shouldRejectAMissingNameAsInvalidEvent() {
            assertThat(rejected("{\"event_id\":\"" + ID + "\"}").code()).isEqualTo("invalid_event");
        }

        @ParameterizedTest
        @ValueSource(strings = {"\"\"", "\"sign up\"", "\"signup!\"", "\"é\"", "true"})
        void shouldRejectInvalidNames(final String name) {
            assertThat(rejected("{\"event_id\":\"" + ID + "\",\"name\":" + name + "}").code())
                    .isEqualTo("invalid_event_name");
        }

        @Test
        void shouldAcceptNamesOfExactly120Characters() {
            accepted("{\"event_id\":\"" + ID + "\",\"name\":\"" + "a".repeat(120) + "\"}");
            assertThat(rejected("{\"event_id\":\"" + ID + "\",\"name\":\"" + "a".repeat(121) + "\"}").code())
                    .isEqualTo("invalid_event_name");
        }

        @Test
        void shouldRejectAPageviewWithoutUrl() {
            // WHEN
            final EventIssueDTO issue = rejected("{\"event_id\":\"" + ID + "\",\"name\":\"pageview\"}");

            // THEN
            assertThat(issue.code()).as("code").isEqualTo("invalid_event_name");
            assertThat(issue.pointer()).as("pointer").isEqualTo("/events/0/url");
        }
    }

    @Nested
    class Revenue {

        @ParameterizedTest
        @CsvSource(delimiter = '|', value = {
            "\"49.99\"                  | 49.99",
            "\"-10\"                    | -10",
            "\"99999999999999.9999\"    | 99999999999999.9999",
            "49.99                      | 49.99",
            "1.5E2                      | 150",
            "12                         | 12",
            "-99999999999999.9999       | -99999999999999.9999"})
        void shouldAcceptAmountsWithinTheColumnsRange(final String amount, final String expected) {
            // WHEN
            final ValidatedEvent event =
                    accepted(event("\"revenue\":{\"amount\":" + amount + ",\"currency\":\"EUR\"}"));

            // THEN
            assertThat(event.revenue()).as("revenue").isNotNull();
            assertThat(event.revenue().amount()).as("amount").isEqualByComparingTo(new BigDecimal(expected));
            assertThat(event.revenue().currency()).as("currency").isEqualTo("EUR");
        }

        @ParameterizedTest
        @ValueSource(strings = {"\"49.99999\"", "49.99999", "1.00000", "\"100000000000000\"", "100000000000000",
            "1E+14", "\"1e2\"", "\"01\"", "\"\"", "null", "true"})
        void shouldRejectAmountsWithMoreThanFourDecimalsOrOutOfRange(final String amount) {
            // WHEN
            final EventIssueDTO issue = rejected(event("\"revenue\":{\"amount\":" + amount + ",\"currency\":\"EUR\"}"));

            // THEN
            assertThat(issue.code()).as("code").isEqualTo("invalid_revenue");
            assertThat(issue.pointer()).as("pointer").isEqualTo("/events/0/revenue/amount");
        }

        @ParameterizedTest
        @ValueSource(strings = {"{\"amount\":\"1\",\"currency\":\"eur\"}", "{\"amount\":\"1\",\"currency\":\"EURO\"}",
            "{\"amount\":\"1\"}", "{\"amount\":\"1\",\"currency\":\"EUR\",\"tax\":\"0\"}", "\"49.99 EUR\""})
        void shouldRejectInvalidCurrenciesAndShapes(final String revenue) {
            assertThat(rejected(event("\"revenue\":" + revenue)).code()).isEqualTo("invalid_revenue");
        }
    }

    @Nested
    class Properties {

        @Test
        void shouldFlattenNestedObjectsToDottedPathsSplitByType() {
            // WHEN
            final ValidatedEvent.Properties properties = accepted(withProperties("""
                    {"plan":"premium","is_trial":false,"items":3,"price":59.99,"coupon":null,
                     "cart":{"value":59.99,"tags":["gift","express"],"meta":{"count":2,"flags":[true,false]}}}"""))
                    .properties();

            // THEN
            assertThat(properties.strings()).as("strings").isEqualTo(Map.of("plan", "premium"));
            assertThat(properties.numbers()).as("numbers")
                    .isEqualTo(Map.of("items", 3.0, "price", 59.99, "cart.value", 59.99, "cart.meta.count", 2.0));
            assertThat(properties.booleans()).as("booleans").isEqualTo(Map.of("is_trial", false));
            assertThat(properties.arrays()).as("arrays").isEqualTo(Map.of("cart.tags", List.of("gift", "express"),
                    "cart.meta.flags", List.of("true", "false")));
            assertThat(properties.nulls()).as("nulls").containsExactly("coupon");
        }

        @Test
        void shouldRecordTheCatalogueTypeOfEveryPath() {
            // WHEN
            final ValidatedEvent.Properties properties = accepted(withProperties("""
                    {"s":"x","i":3,"whole":3.0,"d":2.5,"b":true,"n":null,"ss":["a"],"is":[1,2],"ds":[1,2.5,3],
                     "bs":[false],"e":[],"o":{"i":-1}}""")).properties();

            // THEN: 3.0 is an integer, as the validator's range check counts it
            assertThat(properties.types()).isEqualTo(Map.ofEntries(Map.entry("s", "string"), Map.entry("i", "integer"),
                    Map.entry("whole", "integer"), Map.entry("d", "decimal"), Map.entry("b", "boolean"),
                    Map.entry("n", "null"), Map.entry("ss", "string[]"), Map.entry("is", "integer[]"),
                    Map.entry("ds", "decimal[]"), Map.entry("bs", "boolean[]"), Map.entry("e", "string[]"),
                    Map.entry("o.i", "integer")));
            assertThat(properties.types()).as("one type per path").hasSize(properties.size());
        }

        @Test
        void shouldKeepNumbersOfArraysAsTheirExactText() {
            assertThat(accepted(withProperties("{\"n\":[1,2.50,-9223372036854775808,1E+2]}")).properties().arrays())
                    .isEqualTo(Map.of("n", List.of("1", "2.50", "-9223372036854775808", "100")));
        }

        @Test
        void shouldAcceptEmptyObjectsAndArrays() {
            // WHEN
            final ValidatedEvent.Properties properties = accepted(withProperties("{\"a\":{},\"b\":[]}")).properties();

            // THEN
            assertThat(properties.arrays()).as("arrays").isEqualTo(Map.of("b", List.of()));
            assertThat(properties.size()).as("paths").isEqualTo(1);
        }

        @Test
        void shouldAcceptFiftyPropertiesAfterFlatteningAndRejectFiftyOne() {
            // GIVEN: 30 at the top and 20 in an object, then one more
            final String fifty = "{" + repeat("\"p%d\":1", 30) + ",\"o\":{" + repeat("\"q%d\":1", 20) + "}}";
            final String fiftyOne = "{" + repeat("\"p%d\":1", 31) + ",\"o\":{" + repeat("\"q%d\":1", 20) + "}}";

            // WHEN / THEN
            assertThat(accepted(withProperties(fifty)).properties().size()).as("paths").isEqualTo(50);
            final EventIssueDTO issue = rejected(withProperties(fiftyOne));
            assertThat(issue.code()).as("code").isEqualTo("property_limit_exceeded");
            assertThat(issue.pointer()).as("pointer").isEqualTo("/events/0/properties");
        }

        @Test
        void shouldRejectAnObjectWithMoreThanFiftyMembersEvenIfTheyAreEmpty() {
            assertThat(rejected(withProperties("{\"o\":{" + repeat("\"e%d\":{}", 51) + "}}")).code())
                    .isEqualTo("property_limit_exceeded");
        }

        @Test
        void shouldRejectAFourthLevel() {
            // WHEN
            final EventIssueDTO issue = rejected(withProperties("{\"a\":{\"b\":{\"c\":{\"d\":1}}}}"));

            // THEN
            assertThat(issue.code()).as("code").isEqualTo("nesting_too_deep");
            assertThat(issue.pointer()).as("pointer").isEqualTo("/events/0/properties/a/b/c");
        }

        @ParameterizedTest
        @ValueSource(strings = {"1a", "a-b", "a.b", "", "ä"})
        void shouldRejectInvalidPropertyNames(final String name) {
            assertThat(rejected(withProperties("{\"ok\":{\"" + name + "\":1}}")).code())
                    .isEqualTo("invalid_property_name");
        }

        @Test
        void shouldAcceptNamesOf64CharactersAndRejectLongerOnes() {
            accepted(withProperties("{\"_" + "a".repeat(63) + "\":1}"));
            assertThat(rejected(withProperties("{\"_" + "a".repeat(64) + "\":1}")).code())
                    .isEqualTo("invalid_property_name");
        }

        @Test
        void shouldEscapeNamesInPointersAndLeaveOutPointersThatAreTooLong() {
            assertThat(rejected(withProperties("{\"a/b~c\":1}")).pointer()).as("escaped pointer")
                    .isEqualTo("/events/0/properties/a~1b~0c");
            assertThat(rejected(withProperties("{\"" + "x-".repeat(200) + "\":1}")).pointer()).as("long pointer")
                    .isNull();
        }

        @ParameterizedTest
        @ValueSource(strings = {"[1,\"a\"]", "[true,1]", "[null]", "[[1]]", "[{}]", "[9223372036854775808]", "[1E400]"})
        void shouldRejectInvalidArrays(final String array) {
            assertThat(rejected(withProperties("{\"a\":" + array + "}")).code()).isEqualTo("invalid_array");
        }

        @Test
        void shouldAcceptFiftyArrayItemsAndRejectFiftyOne() {
            accepted(withProperties("{\"a\":[" + repeat("%d", 50) + "]}"));
            assertThat(rejected(withProperties("{\"a\":[" + repeat("%d", 51) + "]}")).code())
                    .isEqualTo("invalid_array");
        }

        @ParameterizedTest
        @ValueSource(strings = {"9223372036854775807", "-9223372036854775808", "1.5", "9223372036854775807.0",
            "1E-400"})
        void shouldAcceptNumbersInRange(final String number) {
            accepted(withProperties("{\"n\":" + number + "}"));
        }

        @ParameterizedTest
        @ValueSource(strings = {"9223372036854775808", "-9223372036854775809", "1E19", "9223372036854775808.0",
            "1E400"})
        void shouldRejectIntegersOutsideTheSigned64BitRange(final String number) {
            // WHEN
            final EventIssueDTO issue = rejected(withProperties("{\"n\":" + number + "}"));

            // THEN
            assertThat(issue.code()).as("code").isEqualTo("number_out_of_range");
            assertThat(issue.pointer()).as("pointer").isEqualTo("/events/0/properties/n");
        }

        @ParameterizedTest
        @ValueSource(strings = {"\"premium\"", "[]", "null"})
        void shouldRejectPropertiesThatAreNotAnObject(final String properties) {
            assertThat(rejected(withProperties(properties)).code()).isEqualTo("invalid_event");
        }
    }

    @Nested
    class Truncation {

        @Test
        void shouldTruncateLongStringsAndWarn() {
            // WHEN
            final EventValidator.Result result = validate(withProperties(
                    "{\"note\":\"" + "a".repeat(1500) + "\",\"tags\":[\"" + "b".repeat(1025) + "\"]}"));

            // THEN
            final EventValidator.Result.Accepted accepted = (EventValidator.Result.Accepted) result;
            assertThat(accepted.event().properties().strings().get("note")).as("note").hasSize(1024);
            assertThat(accepted.event().properties().arrays().get("tags").getFirst()).as("tag").hasSize(1024);
            assertThat(accepted.event().warned()).as("warned").isTrue();
            assertThat(accepted.warnings()).extracting(EventIssueDTO::code, EventIssueDTO::pointer).containsExactly(
                    org.assertj.core.groups.Tuple.tuple("value_truncated", "/events/0/properties/note"),
                    org.assertj.core.groups.Tuple.tuple("value_truncated", "/events/0/properties/tags/0"));
        }

        @Test
        void shouldCountCharactersNotUtf16UnitsAndNeverSplitAPair() {
            // GIVEN: 1,024 emoji are 2,048 UTF-16 units, but 1,024 characters
            final String emoji = "😀".repeat(1024);

            // WHEN
            final EventValidator.Result exact = validate(withProperties("{\"e\":\"" + emoji + "\"}"));
            final EventValidator.Result longer = validate(withProperties("{\"e\":\"" + emoji + "😀\"}"));

            // THEN
            assertThat(((EventValidator.Result.Accepted) exact).warnings()).as("warnings at the limit").isEmpty();
            assertThat(((EventValidator.Result.Accepted) longer).event().properties().strings().get("e"))
                    .as("truncated value").isEqualTo(emoji);
        }
    }

    @Nested
    class Server {

        private ValidatedEvent server(final String event) {
            final EventValidator.Result result = EventValidator.validate(JSON.readTree(event), 0, RECEIVED_AT, true);
            assertThat(result).as("result of %s", event).isInstanceOf(EventValidator.Result.Accepted.class);
            return ((EventValidator.Result.Accepted) result).event();
        }

        private EventIssueDTO serverRejected(final String event) {
            final EventValidator.Result result = EventValidator.validate(JSON.readTree(event), 0, RECEIVED_AT, true);
            assertThat(result).as("result of %s", event).isInstanceOf(EventValidator.Result.Rejected.class);
            return ((EventValidator.Result.Rejected) result).issue();
        }

        @ParameterizedTest
        @ValueSource(strings = {"2026-12-09T10:00:00Z", "2026-12-16T10:05:00Z", "2026-12-16T11:00:00+01:00",
            "2026-12-14T08:30:00.123Z"})
        void shouldKeepATimestampWithinTheWindow(final String timestamp) {
            // WHEN
            final ValidatedEvent event = server(event("\"timestamp\":\"" + timestamp + "\""));

            // THEN
            assertThat(event.timestamp()).as("timestamp").isEqualTo(java.time.OffsetDateTime.parse(timestamp).toInstant());
            assertThat(event.receivedAt()).as("received at").isEqualTo(RECEIVED_AT);
        }

        @ParameterizedTest
        @ValueSource(strings = {"2026-12-09T09:59:59.999Z", "2026-12-16T10:05:00.001Z", "2020-01-01T00:00:00Z"})
        void shouldRejectATimestampOutsideTheWindow(final String timestamp) {
            // WHEN
            final EventIssueDTO issue = serverRejected(event("\"timestamp\":\"" + timestamp + "\""));

            // THEN
            assertThat(issue.code()).as("code").isEqualTo("timestamp_out_of_range");
            assertThat(issue.pointer()).as("pointer").isEqualTo("/events/0/timestamp");
        }

        @Test
        void shouldUseTheReceiveTimeWithoutATimestamp() {
            // WHEN / THEN
            assertThat(server(event("")).timestamp()).as("timestamp").isEqualTo(RECEIVED_AT);
        }

        @Test
        void shouldKeepTheContextForServersOnly() {
            // GIVEN
            final String sent = event("\"context\":{\"ip\":\"2001:db8::1\",\"user_agent\":\"Mozilla/5.0\"}");

            // WHEN
            final ValidatedEvent fromServer = server(sent);
            final ValidatedEvent fromBrowser = accepted(sent);

            // THEN
            assertThat(fromServer.context()).as("server context")
                    .isEqualTo(new ValidatedEvent.Context(java.net.InetAddress.ofLiteral("2001:db8::1"), "Mozilla/5.0"));
            assertThat(fromServer.context().toString()).as("context as text").doesNotContain("2001")
                    .doesNotContain("Mozilla");
            assertThat(fromBrowser.context()).as("browser context").isNull();
            assertThat(server(event("\"context\":{\"ip\":\"192.0.2.1\"}")).context()).as("address only")
                    .isEqualTo(new ValidatedEvent.Context(java.net.InetAddress.ofLiteral("192.0.2.1"), null));
            assertThat(server(event("")).context()).as("no context").isNull();
        }
    }
}

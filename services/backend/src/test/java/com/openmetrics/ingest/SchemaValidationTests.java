package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.benmanes.caffeine.cache.Ticker;
import com.openmetrics.schemas.lookup.PropertyRule;
import com.openmetrics.schemas.lookup.SchemaRules;
import com.openmetrics.sites.trackingkeys.ValidationMode;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.dao.DataAccessResourceFailureException;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.json.JsonMapper;

class SchemaValidationTests {

    private static final ObjectReader JSON = EventValidator.reader(JsonMapper.builder().build());

    private static final UUID SITE = UUID.fromString("0193b9e2-0000-7000-8000-000000000002");

    private static final String ID = "0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e";

    /** Schemas by event name and version; the latest version of a name is its highest. */
    private final Map<String, Map<Integer, SchemaRules>> schemas = new HashMap<>();

    private final List<SchemaValidation.Key> lookups = new ArrayList<>();

    private final SchemaValidation validation = new SchemaValidation(this::lookup,
            TestIngestProperties.of("key-cache-ttl", "1m"), Ticker.systemTicker());

    private Optional<SchemaRules> lookup(final SchemaValidation.Key key) {
        lookups.add(key);
        final Map<Integer, SchemaRules> versions = schemas.getOrDefault(key.eventName(), Map.of());
        if (key.version() != null) {
            return Optional.ofNullable(versions.get(key.version()));
        }
        return versions.keySet().stream().max(Integer::compare).map(versions::get);
    }

    private void schema(final String name, final int version, final PropertyRule... properties) {
        schemas.computeIfAbsent(name, ignored -> new HashMap<>()).put(version, new SchemaRules(version,
                List.of(properties)));
    }

    private static PropertyRule rule(final String path, final String type, final boolean required,
            final String... allowed) {
        return new PropertyRule(path, type, required, allowed.length == 0 ? null : Set.of(allowed));
    }

    /** An event called {@code name} with the given members after event_id and name, valid by the protocol. */
    private static ValidatedEvent event(final String name, final String members) {
        final String json = "{\"event_id\":\"" + ID + "\",\"name\":\"" + name + "\""
                + (members.isEmpty() ? "" : "," + members) + "}";
        final EventValidator.Result result = EventValidator.validate(JSON.readTree(json), 3,
                Instant.parse("2026-12-25T10:00:00Z"));
        assertThat(result).as("protocol result of %s", json).isInstanceOf(EventValidator.Result.Accepted.class);
        return ((EventValidator.Result.Accepted) result).event();
    }

    private static ValidatedEvent signup(final String properties) {
        return event("signup", "\"properties\":" + properties);
    }

    private SchemaValidation.Outcome check(final ValidationMode mode, final ValidatedEvent event) {
        return validation.check(SITE, mode, event, 3, ID);
    }

    private EventIssueDTO rejected(final ValidatedEvent event) {
        final SchemaValidation.Outcome outcome = check(ValidationMode.ENFORCE, event);
        assertThat(outcome).as("outcome in enforce mode").isInstanceOf(SchemaValidation.Rejected.class);
        return ((SchemaValidation.Rejected) outcome).issue();
    }

    private ValidatedEvent valid(final ValidatedEvent event) {
        final SchemaValidation.Outcome outcome = check(ValidationMode.ENFORCE, event);
        assertThat(outcome).as("outcome in enforce mode").isInstanceOf(SchemaValidation.Stored.class);
        assertThat(((SchemaValidation.Stored) outcome).warning()).as("warning").isNull();
        return ((SchemaValidation.Stored) outcome).event();
    }

    @Nested
    class Modes {

        @Test
        void shouldCheckNothingWhenOff() {
            // GIVEN: an event that breaks its schema
            schema("signup", 1, rule("plan", "string", true));
            final ValidatedEvent event = signup("{}");

            // WHEN
            final SchemaValidation.Outcome outcome = check(ValidationMode.OFF, event);

            // THEN
            assertThat(outcome).isEqualTo(new SchemaValidation.Stored(event, null));
            assertThat(event.validationStatus()).isEqualTo("unvalidated");
            assertThat(lookups).as("schema lookups when off").isEmpty();
        }

        @Test
        void shouldStoreAndWarnAnEventThatBreaksItsSchemaInWarnMode() {
            // GIVEN
            schema("signup", 2, rule("plan", "string", true));

            // WHEN
            final SchemaValidation.Outcome outcome = check(ValidationMode.WARN, signup("{}"));

            // THEN
            assertThat(outcome).isInstanceOf(SchemaValidation.Stored.class);
            final SchemaValidation.Stored stored = (SchemaValidation.Stored) outcome;
            assertThat(stored.event().validationStatus()).isEqualTo("warned");
            assertThat(stored.warning()).isEqualTo(new EventIssueDTO(3, ID, "schema_warning",
                    "/events/3/properties/plan", "The property plan is required by schema version 2."));
        }

        @Test
        void shouldRejectAnEventThatBreaksItsSchemaInEnforceMode() {
            // GIVEN
            schema("signup", 2, rule("plan", "string", true));

            // WHEN
            final EventIssueDTO issue = rejected(signup("{}"));

            // THEN
            assertThat(issue).isEqualTo(new EventIssueDTO(3, ID, "schema_violation", "/events/3/properties/plan",
                    "The property plan is required by schema version 2."));
        }

        @ParameterizedTest
        @CsvSource({"WARN", "ENFORCE"})
        void shouldMarkAnEventThatMatchesItsSchemaValid(final ValidationMode mode) {
            // GIVEN
            schema("signup", 1, rule("plan", "string", true));

            // WHEN
            final SchemaValidation.Outcome outcome = check(mode, signup("{\"plan\":\"pro\"}"));

            // THEN
            assertThat(outcome).isInstanceOf(SchemaValidation.Stored.class);
            assertThat(((SchemaValidation.Stored) outcome).warning()).isNull();
            assertThat(((SchemaValidation.Stored) outcome).event().validationStatus()).isEqualTo("valid");
        }

        @Test
        void shouldKeepAnEventWithATruncatedValueWarnedWhenItMatchesItsSchema() {
            // GIVEN: a string over 1,024 characters is cut by the protocol validator, which marks the event warned
            schema("signup", 1, rule("plan", "string", true));
            final ValidatedEvent event = signup("{\"plan\":\"" + "x".repeat(1_100) + "\"}");

            // WHEN
            final ValidatedEvent checked = valid(event);

            // THEN
            assertThat(checked.validationStatus()).isEqualTo("warned");
            assertThat(checked.schemaChecked()).isTrue();
        }

        @Test
        void shouldRejectAnEventWithoutASchemaOnlyInEnforceMode() {
            // GIVEN: no schemas
            final ValidatedEvent event = signup("{}");

            // WHEN
            final SchemaValidation.Outcome warned = check(ValidationMode.WARN, event);
            final EventIssueDTO enforced = rejected(event);

            // THEN
            assertThat(warned).as("warn mode").isEqualTo(new SchemaValidation.Stored(event, null));
            assertThat(enforced).isEqualTo(new EventIssueDTO(3, ID, "unknown_event", "/events/3/name",
                    "No schema is registered for this event name, and the environment's validation mode is "
                            + "enforce."));
        }

        @Test
        void shouldNeverCheckPageviews() {
            // GIVEN: even a schema called pageview is not used
            schema("pageview", 1, rule("plan", "string", true));
            final ValidatedEvent pageview = event("pageview", "\"url\":\"https://shop.example.com/\"");

            // WHEN
            final SchemaValidation.Outcome outcome = check(ValidationMode.ENFORCE, pageview);

            // THEN
            assertThat(outcome).isEqualTo(new SchemaValidation.Stored(pageview, null));
            assertThat(lookups).isEmpty();
        }
    }

    @Nested
    class Versions {

        @Test
        void shouldCheckTheLatestVersionWhenTheEventSendsNone() {
            // GIVEN: version 2 requires plan, version 1 did not
            schema("signup", 1);
            schema("signup", 2, rule("plan", "string", true));

            // WHEN
            final EventIssueDTO issue = rejected(signup("{}"));

            // THEN
            assertThat(issue.detail()).contains("schema version 2");
        }

        @Test
        void shouldCheckTheVersionTheEventSends() {
            // GIVEN
            schema("signup", 1);
            schema("signup", 2, rule("plan", "string", true));

            // WHEN
            final ValidatedEvent event = valid(event("signup", "\"schema_version\":1"));

            // THEN
            assertThat(event.validationStatus()).isEqualTo("valid");
            assertThat(lookups).containsExactly(new SchemaValidation.Key(SITE, "signup", 1));
        }

        @Test
        void shouldTreatAVersionThatDoesNotExistAsABrokenSchema() {
            // GIVEN
            schema("signup", 1);

            // WHEN
            final EventIssueDTO enforced = rejected(event("signup", "\"schema_version\":7"));
            final SchemaValidation.Outcome warned = check(ValidationMode.WARN, event("signup", "\"schema_version\":7"));

            // THEN
            assertThat(enforced).isEqualTo(new EventIssueDTO(3, ID, "schema_violation", "/events/3/schema_version",
                    "The event's schema has no version with this number."));
            assertThat(((SchemaValidation.Stored) warned).warning().code()).isEqualTo("schema_warning");
        }

        @Test
        void shouldTreatAVersionOfAnEventWithoutSchemaAsAnUnknownEvent() {
            // GIVEN: no schemas

            // WHEN
            final EventIssueDTO enforced = rejected(event("signup", "\"schema_version\":1"));
            final SchemaValidation.Outcome warned = check(ValidationMode.WARN, event("signup", "\"schema_version\":1"));

            // THEN
            assertThat(enforced.code()).isEqualTo("unknown_event");
            assertThat(((SchemaValidation.Stored) warned).warning()).isNull();
            assertThat(((SchemaValidation.Stored) warned).event().validationStatus()).isEqualTo("unvalidated");
        }
    }

    @Nested
    class Properties {

        @Test
        void shouldAllowAnOptionalPropertyToBeMissingOrNull() {
            // GIVEN
            schema("signup", 1, rule("coupon", "string", false));

            // WHEN / THEN
            assertThat(valid(signup("{}")).validationStatus()).isEqualTo("valid");
            assertThat(valid(signup("{\"coupon\":null}")).validationStatus()).isEqualTo("valid");
        }

        @Test
        void shouldTreatNullAsMissingForARequiredProperty() {
            // GIVEN
            schema("signup", 1, rule("plan", "string", true));

            // WHEN
            final EventIssueDTO issue = rejected(signup("{\"plan\":null}"));

            // THEN
            assertThat(issue.detail()).isEqualTo("The property plan is required by schema version 1.");
        }

        @Test
        void shouldPointToANestedPropertyWithSlashes() {
            // GIVEN
            schema("signup", 1, rule("cart.total", "decimal", true));

            // WHEN
            final EventIssueDTO issue = rejected(signup("{\"cart\":{\"total\":\"high\"}}"));

            // THEN
            assertThat(issue.pointer()).isEqualTo("/events/3/properties/cart/total");
            assertThat(issue.detail()).isEqualTo("The property cart.total must be of type decimal (schema version 1).");
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', textBlock = """
                string    | "pro"          | true
                string    | 1              | false
                integer   | 3              | true
                integer   | 3.0            | true
                integer   | 3.5            | false
                integer   | "3"            | false
                decimal   | 3              | true
                decimal   | 3.5            | true
                decimal   | true           | false
                boolean   | false          | true
                boolean   | "false"        | false
                string[]  | ["a","b"]      | true
                string[]  | "a"            | false
                string[]  | [1]            | false
                integer[] | [1,2]          | true
                integer[] | [1,2.5]        | false
                decimal[] | [1,2]          | true
                decimal[] | [1.5]          | true
                boolean[] | [true]         | true
                boolean[] | []             | true
                integer[] | []             | true
                string    | []             | false
                integer   | [1]            | false
                """)
        void shouldCheckTheDeclaredType(final String type, final String value, final boolean matches) {
            // GIVEN
            schema("signup", 1, rule("value", type, true));

            // WHEN
            final SchemaValidation.Outcome outcome = check(ValidationMode.ENFORCE, signup("{\"value\":" + value + "}"));

            // THEN
            assertThat(outcome).as("%s against %s", value, type)
                    .isInstanceOf(matches ? SchemaValidation.Stored.class : SchemaValidation.Rejected.class);
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', textBlock = """
                string    | "pro"            | true
                string    | "enterprise"     | false
                string    | "Pro"            | false
                integer   | 2                | true
                integer   | 2.0              | true
                integer   | 3                | false
                decimal   | 1.5              | true
                decimal   | 1.50             | true
                decimal   | 2                | true
                decimal   | 0.1              | true
                decimal   | 1.25             | false
                string[]  | ["pro","free"]   | true
                string[]  | ["pro","other"]  | false
                integer[] | [2,2]            | true
                decimal[] | [0.1,2]          | true
                decimal[] | [0.1,3]          | false
                string[]  | []               | true
                """)
        void shouldCheckTheAllowedValues(final String type, final String value, final boolean allowed) {
            // GIVEN
            final String[] values = type.startsWith("string")
                    ? new String[] {"pro", "free"}
                    : type.startsWith("integer") ? new String[] {"1", "2"} : new String[] {"0.1", "1.5", "2"};
            schema("signup", 1, rule("value", type, true, values));

            // WHEN
            final SchemaValidation.Outcome outcome = check(ValidationMode.ENFORCE, signup("{\"value\":" + value + "}"));

            // THEN
            assertThat(outcome).as("%s against %s", value, type)
                    .isInstanceOf(allowed ? SchemaValidation.Stored.class : SchemaValidation.Rejected.class);
            if (!allowed) {
                assertThat(((SchemaValidation.Rejected) outcome).issue().detail())
                        .isEqualTo("The property value has a value that schema version 1 does not allow.");
            }
        }

        @Test
        void shouldCompareLargeIntegersExactly() {
            // GIVEN: 2^53 - 1, the largest integer a schema allows
            schema("signup", 1, rule("id", "integer", true, PropertyRule.canonical(new BigDecimal("9007199254740991"))));

            // WHEN / THEN
            assertThat(valid(signup("{\"id\":9007199254740991}")).validationStatus()).isEqualTo("valid");
            assertThat(rejected(signup("{\"id\":9007199254740990}")).code()).isEqualTo("schema_violation");
        }

        @Test
        void shouldAllowPropertiesTheSchemaDoesNotDeclare() {
            // GIVEN
            schema("signup", 1, rule("plan", "string", true));

            // WHEN / THEN
            assertThat(valid(signup("{\"plan\":\"pro\",\"source\":\"ad\",\"cart\":{\"items\":3}}"))
                    .validationStatus()).isEqualTo("valid");
        }

        @Test
        void shouldReportTheFirstBrokenPropertyByPath() {
            // GIVEN
            schema("signup", 1, rule("a", "string", true), rule("b", "integer", true));

            // WHEN
            final EventIssueDTO issue = rejected(signup("{\"b\":\"x\"}"));

            // THEN
            assertThat(issue.pointer()).isEqualTo("/events/3/properties/a");
        }

        @Test
        void shouldAcceptAnEventForASchemaWithoutProperties() {
            // GIVEN
            schema("signup", 1);

            // WHEN / THEN
            assertThat(valid(signup("{\"anything\":1}")).validationStatus()).isEqualTo("valid");
        }
    }

    @Nested
    class Cache {

        @Test
        void shouldReadEachSchemaOnceWithinTheCacheLifetime() {
            // GIVEN
            final AtomicLong nanos = new AtomicLong();
            final List<SchemaValidation.Key> reads = new ArrayList<>();
            final SchemaValidation cached = new SchemaValidation(key -> {
                reads.add(key);
                return Optional.of(new SchemaRules(1, List.of()));
            }, TestIngestProperties.of("key-cache-ttl", "1m"), nanos::get);

            // WHEN
            cached.check(SITE, ValidationMode.ENFORCE, signup("{}"), 0, ID);
            cached.check(SITE, ValidationMode.WARN, signup("{}"), 1, ID);
            nanos.addAndGet(Duration.ofSeconds(61).toNanos());
            cached.check(SITE, ValidationMode.ENFORCE, signup("{}"), 2, ID);

            // THEN
            assertThat(reads).hasSize(2);
        }

        @Test
        void shouldNotCacheAFailedRead() {
            // GIVEN
            final AtomicLong calls = new AtomicLong();
            final SchemaValidation failing = new SchemaValidation(key -> {
                if (calls.incrementAndGet() == 1) {
                    throw new DataAccessResourceFailureException("PostgreSQL is down");
                }
                return Optional.empty();
            }, TestIngestProperties.of("key-cache-ttl", "1m"), Ticker.systemTicker());

            // WHEN / THEN
            assertThatThrownBy(() -> failing.check(SITE, ValidationMode.ENFORCE, signup("{}"), 0, ID))
                    .isInstanceOf(DataAccessResourceFailureException.class);
            assertThat(failing.check(SITE, ValidationMode.ENFORCE, signup("{}"), 0, ID))
                    .isInstanceOf(SchemaValidation.Rejected.class);
        }
    }
}

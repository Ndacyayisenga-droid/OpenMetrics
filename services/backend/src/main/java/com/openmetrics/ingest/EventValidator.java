package com.openmetrics.ingest;

import java.io.Serial;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.cfg.JsonNodeFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Checks one event of a tracking request against the tracking protocol and turns it into a {@link ValidatedEvent}
 * (docs/ARCHITECTURE.md sections 7.1 and 7.2, contracts/tracking-protocol.schema.json).
 *
 * <p>An event is rejected with the first rule it breaks, with an event-level reason code from
 * contracts/reason-codes.yaml: {@code invalid_event} for its shape, then {@code invalid_event_id},
 * {@code invalid_event_name}, {@code invalid_revenue}, and for properties {@code invalid_property_name},
 * {@code nesting_too_deep}, {@code invalid_array}, {@code number_out_of_range} and
 * {@code property_limit_exceeded}. Strings longer than 1,024 characters are truncated and reported with the
 * warning {@code value_truncated}.
 *
 * <p>With a browser key, the event's {@code timestamp} is checked but ignored, and the receive time is used;
 * {@code context} is checked but ignored. With a secret API key (a server), the {@code timestamp} is used if it lies
 * between {@value #SERVER_TIMESTAMP_DAYS_BEFORE} days before and {@value #SERVER_TIMESTAMP_MINUTES_AFTER} minutes after
 * the receive time ({@code timestamp_out_of_range} otherwise), and {@code context} is kept in memory for enrichment.
 * Not checked here: the URL's hostname (by
 * {@link TrackingController}, which knows the site) and the site-wide
 * limits on event names and property paths (by {@link ObservedProperties}).
 *
 * <p>Events must be read with {@link #reader}, so integer ranges and decimal places are checked on the JSON text,
 * not on a {@code double}.
 */
final class EventValidator {

    /** Properties per event after flattening, and members per properties object. */
    static final int MAX_PROPERTIES = 50;

    /** Segments of a property path. */
    static final int MAX_DEPTH = 3;

    /** Items of an array value. */
    static final int MAX_ARRAY_ITEMS = 50;

    /** Characters of a string value; longer ones are truncated. */
    static final int MAX_STRING_CHARS = 1024;

    /** How old a server's {@code timestamp} may be (tracking protocol, {@code server_timestamp_window}). */
    static final int SERVER_TIMESTAMP_DAYS_BEFORE = 7;

    /** How far in the future a server's {@code timestamp} may be, for clocks that run ahead. */
    static final int SERVER_TIMESTAMP_MINUTES_AFTER = 5;

    /** Characters of {@code context.user_agent}. */
    static final int MAX_USER_AGENT_CHARS = 1024;

    private static final Set<String> MEMBERS = Set.of("event_id", "name", "url", "referrer", "timestamp",
            "schema_version", "revenue", "properties", "context");

    private static final Pattern UUID_TEXT = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    private static final Pattern UUID_V7 = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-7[0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$");

    private static final Pattern EVENT_NAME = Pattern.compile("^[A-Za-z0-9_.:-]{1,120}$");

    private static final Pattern PROPERTY_NAME = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]{0,63}$");

    /**
     * An absolute http(s) URL with a host. Deliberately looser than {@link java.net.URI}: browsers leave characters
     * such as {@code |} and {@code {}} unencoded in {@code location.href}, and such page views must not be lost.
     */
    private static final Pattern HTTP_URL =
            Pattern.compile("^[Hh][Tt][Tt][Pp][Ss]?://[^/?#\\s\\p{Cntrl}]+[^\\s\\p{Cntrl}]*$");

    /** An absolute URI of any scheme ({@code android-app://} referrers exist), without spaces or controls. */
    private static final Pattern ABSOLUTE_URI = Pattern.compile("^[A-Za-z][A-Za-z0-9+.-]*:[^\\s\\p{Cntrl}]+$");

    private static final Pattern AMOUNT = Pattern.compile("^-?(0|[1-9][0-9]{0,13})(\\.[0-9]{1,4})?$");

    private static final Pattern CURRENCY = Pattern.compile("^[A-Z]{3}$");

    private static final Pattern IPV4 = Pattern.compile(
            "^((25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])\\.){3}(25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])$");

    private static final Pattern IPV6_CHARACTERS = Pattern.compile("^[0-9A-Fa-f:.]+$");

    /** Revenue amounts are below this in absolute value: the range of the {@code Decimal(18, 4)} column. */
    private static final BigDecimal REVENUE_LIMIT = new BigDecimal("1E+14");

    private static final BigDecimal LONG_MIN = BigDecimal.valueOf(Long.MIN_VALUE);

    private static final BigDecimal LONG_MAX = BigDecimal.valueOf(Long.MAX_VALUE);

    private EventValidator() {
    }

    /**
     * A reader for tracking requests that keeps every number exact: decimals as {@link BigDecimal} with their
     * trailing zeros, so {@code 1.00000} still has 5 decimal places.
     *
     * @param json the application's JSON mapper
     * @return the reader
     */
    static ObjectReader reader(final JsonMapper json) {
        return json.reader()
                .with(JsonNodeFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .without(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES);
    }

    /**
     * Validates one event sent with a browser key.
     *
     * @param event the event as sent
     * @param index its position in the request's {@code events} array
     * @param receivedAt when the request was received
     * @return the accepted event with its warnings, or the reason it was rejected
     */
    static Result validate(final JsonNode event, final int index, final Instant receivedAt) {
        return validate(event, index, receivedAt, false);
    }

    /**
     * Validates one event.
     *
     * @param event the event as sent
     * @param index its position in the request's {@code events} array
     * @param receivedAt when the request was received
     * @param server whether the event was sent with a secret API key, whose {@code timestamp} and {@code context}
     *     are used
     * @return the accepted event with its warnings, or the reason it was rejected
     */
    static Result validate(final JsonNode event, final int index, final Instant receivedAt, final boolean server) {
        Objects.requireNonNull(event, "event must not be null");
        Objects.requireNonNull(receivedAt, "receivedAt must not be null");
        final @Nullable String eventId = eventIdOf(event);
        final List<EventIssueDTO> warnings = new ArrayList<>();
        try {
            final ValidatedEvent validated = new Check(index, eventId, warnings, server).event(event, receivedAt);
            return new Result.Accepted(validated, warnings);
        } catch (final Rejection rejection) {
            return new Result.Rejected(new EventIssueDTO(index, eventId, rejection.code, rejection.pointer,
                    rejection.detail));
        }
    }

    /** The outcome of validating one event. */
    sealed interface Result {

        /**
         * The event is valid; it may have been changed, as its warnings say.
         *
         * @param event the event to store
         * @param warnings the changes, with warn reason codes
         */
        record Accepted(ValidatedEvent event, List<EventIssueDTO> warnings) implements Result {

            public Accepted {
                Objects.requireNonNull(event, "event must not be null");
                warnings = List.copyOf(warnings);
            }
        }

        /**
         * The event is not stored.
         *
         * @param issue the reason, with a reject_event reason code
         */
        record Rejected(EventIssueDTO issue) implements Result {

            public Rejected {
                Objects.requireNonNull(issue, "issue must not be null");
            }
        }
    }

    /** The {@code event_id} to repeat in issues: present and a UUID of any version, as sent. */
    private static @Nullable String eventIdOf(final JsonNode event) {
        final @Nullable JsonNode id = event.isObject() ? event.get("event_id") : null;
        return id != null && id.isString() && UUID_TEXT.matcher(id.asString()).matches() ? id.asString() : null;
    }

    /** JSON Pointer escaping of one reference token (RFC 6901). */
    private static String token(final String name) {
        return name.replace("~", "~0").replace("/", "~1");
    }

    /** The checks of one event; a broken rule ends them with a {@link Rejection}. */
    private static final class Check {

        private final int index;

        private final @Nullable String eventId;

        private final List<EventIssueDTO> warnings;

        private final Map<String, String> strings = new LinkedHashMap<>();

        private final Map<String, Double> numbers = new LinkedHashMap<>();

        private final Map<String, Boolean> booleans = new LinkedHashMap<>();

        private final Map<String, List<String>> arrays = new LinkedHashMap<>();

        private final List<String> nulls = new ArrayList<>();

        private final Map<String, String> types = new LinkedHashMap<>();

        private final boolean server;

        private Check(final int index, final @Nullable String eventId, final List<EventIssueDTO> warnings,
                final boolean server) {
            this.index = index;
            this.eventId = eventId;
            this.warnings = warnings;
            this.server = server;
        }

        private String pointer(final String member) {
            return "/events/" + index + (member.isEmpty() ? "" : "/" + member);
        }

        private ValidatedEvent event(final JsonNode event, final Instant receivedAt) {
            if (!event.isObject()) {
                throw new Rejection("invalid_event", pointer(""), "An event must be a JSON object.");
            }
            for (final String member : event.propertyNames()) {
                if (!MEMBERS.contains(member)) {
                    throw new Rejection("invalid_event", pointer(token(member)),
                            "Unknown member. An event has only event_id, name, url, referrer, timestamp, "
                                    + "schema_version, revenue, properties and context; the environment comes from "
                                    + "the key.");
                }
            }
            final UUID id = eventId(event.get("event_id"));
            final String name = name(event.get("name"));
            final @Nullable String url = optionalText(event.get("url"), "url", HTTP_URL,
                    "url must be an absolute http or https URL.");
            if ("pageview".equals(name) && url == null) {
                throw new Rejection("invalid_event_name", pointer("url"), "A pageview needs a url.");
            }
            final @Nullable String referrer = optionalText(event.get("referrer"), "referrer", ABSOLUTE_URI,
                    "referrer must be an absolute URL.");
            final Instant timestamp = timestamp(event.get("timestamp"), receivedAt);
            final @Nullable Integer schemaVersion = schemaVersion(event.get("schema_version"));
            final ValidatedEvent.@Nullable Revenue revenue = revenue(event.get("revenue"));
            final ValidatedEvent.@Nullable Context context = context(event.get("context"));
            final ValidatedEvent.Properties properties = properties(event.get("properties"));
            return new ValidatedEvent(id, name, url, referrer, timestamp, receivedAt, schemaVersion, revenue,
                    properties, !warnings.isEmpty(), false, context);
        }

        private UUID eventId(final @Nullable JsonNode id) {
            if (id == null) {
                throw new Rejection("invalid_event", pointer("event_id"), "event_id is required.");
            }
            if (!id.isString() || !UUID_V7.matcher(id.asString()).matches()) {
                throw new Rejection("invalid_event_id", pointer("event_id"), "event_id must be a UUIDv7.");
            }
            return UUID.fromString(id.asString());
        }

        private String name(final @Nullable JsonNode name) {
            if (name == null) {
                throw new Rejection("invalid_event", pointer("name"), "name is required.");
            }
            if (!name.isString() || !EVENT_NAME.matcher(name.asString()).matches()) {
                throw new Rejection("invalid_event_name", pointer("name"),
                        "name must be 1 to 120 characters from A-Z, a-z, 0-9 and _ . : -");
            }
            return name.asString();
        }

        private @Nullable String optionalText(final @Nullable JsonNode value, final String member,
                final Pattern pattern, final String detail) {
            if (value == null) {
                return null;
            }
            if (!value.isString() || !pattern.matcher(value.asString()).matches()) {
                throw new Rejection("invalid_event", pointer(member), detail);
            }
            return value.asString();
        }

        /**
         * The event time: the receive time for browser keys, whose clocks are not trusted (section 7.1), and the
         * {@code timestamp} of a server if it sent one within the window.
         */
        private Instant timestamp(final @Nullable JsonNode timestamp, final Instant receivedAt) {
            if (timestamp == null) {
                return receivedAt;
            }
            final String detail = "timestamp must be an RFC 3339 date and time with a time zone.";
            if (!timestamp.isString()) {
                throw new Rejection("invalid_event", pointer("timestamp"), detail);
            }
            final Instant time;
            try {
                time = OffsetDateTime.parse(timestamp.asString().toUpperCase(Locale.ROOT)).toInstant();
            } catch (final DateTimeParseException exception) {
                throw new Rejection("invalid_event", pointer("timestamp"), detail);
            }
            if (!server) {
                return receivedAt;
            }
            if (time.isBefore(receivedAt.minus(Duration.ofDays(SERVER_TIMESTAMP_DAYS_BEFORE)))
                    || time.isAfter(receivedAt.plus(Duration.ofMinutes(SERVER_TIMESTAMP_MINUTES_AFTER)))) {
                throw new Rejection("timestamp_out_of_range", pointer("timestamp"), "timestamp must be between "
                        + SERVER_TIMESTAMP_DAYS_BEFORE + " days before and " + SERVER_TIMESTAMP_MINUTES_AFTER
                        + " minutes after the time the request was received.");
            }
            return time;
        }

        private @Nullable Integer schemaVersion(final @Nullable JsonNode version) {
            if (version == null) {
                return null;
            }
            if (!version.isNumber() || !isInteger(version.decimalValue())
                    || version.decimalValue().compareTo(BigDecimal.ONE) < 0
                    || version.decimalValue().compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) > 0) {
                throw new Rejection("invalid_event", pointer("schema_version"),
                        "schema_version must be an integer from 1 to 2147483647.");
            }
            return version.decimalValue().intValueExact();
        }

        private ValidatedEvent.@Nullable Revenue revenue(final @Nullable JsonNode revenue) {
            if (revenue == null) {
                return null;
            }
            if (!revenue.isObject() || revenue.size() != 2 || !revenue.has("amount") || !revenue.has("currency")) {
                throw new Rejection("invalid_revenue", pointer("revenue"),
                        "revenue must be an object with exactly amount and currency.");
            }
            final JsonNode amount = revenue.get("amount");
            final BigDecimal value;
            if (amount.isString() && AMOUNT.matcher(amount.asString()).matches()) {
                value = new BigDecimal(amount.asString());
            } else if (amount.isNumber() && amount.decimalValue().scale() <= 4
                    && amount.decimalValue().abs().compareTo(REVENUE_LIMIT) < 0) {
                value = amount.decimalValue();
            } else {
                throw new Rejection("invalid_revenue", pointer("revenue/amount"),
                        "amount must be a decimal with at most 14 digits before and 4 after the decimal point.");
            }
            final JsonNode currency = revenue.get("currency");
            if (!currency.isString() || !CURRENCY.matcher(currency.asString()).matches()) {
                throw new Rejection("invalid_revenue", pointer("revenue/currency"),
                        "currency must be an upper-case ISO 4217 code.");
            }
            return new ValidatedEvent.Revenue(value, currency.asString());
        }

        /** A server's context of the end user, or {@code null} for browser keys, which use the connection's. */
        private ValidatedEvent.@Nullable Context context(final @Nullable JsonNode context) {
            if (context == null) {
                return null;
            }
            if (!context.isObject()) {
                throw new Rejection("invalid_event", pointer("context"), "context must be an object.");
            }
            for (final String member : context.propertyNames()) {
                final JsonNode value = context.get(member);
                final boolean valid = switch (member) {
                    case "ip" -> value.isString() && isIpAddress(value.asString());
                    case "user_agent" -> value.isString() && !value.asString().isEmpty()
                            && value.asString().codePointCount(0, value.asString().length()) <= MAX_USER_AGENT_CHARS;
                    default -> false;
                };
                if (!valid) {
                    throw new Rejection("invalid_event", pointer("context/" + token(member)),
                            "context has only ip, an IPv4 or IPv6 address, and user_agent, 1 to 1024 characters.");
                }
            }
            if (!server) {
                return null;
            }
            final @Nullable JsonNode ip = context.get("ip");
            final @Nullable JsonNode userAgent = context.get("user_agent");
            return new ValidatedEvent.Context(ip == null ? null : address(ip.asString()),
                    userAgent == null ? null : userAgent.asString());
        }

        private ValidatedEvent.Properties properties(final @Nullable JsonNode properties) {
            if (properties == null) {
                return ValidatedEvent.Properties.NONE;
            }
            if (!properties.isObject()) {
                throw new Rejection("invalid_event", pointer("properties"), "properties must be an object.");
            }
            flatten(properties, "", pointer("properties"), 1);
            return new ValidatedEvent.Properties(strings, numbers, booleans, arrays, nulls, types);
        }

        private void flatten(final JsonNode object, final String prefix, final String at, final int depth) {
            if (object.size() > MAX_PROPERTIES) {
                throw new Rejection("property_limit_exceeded", at,
                        "An event has at most " + MAX_PROPERTIES + " properties.");
            }
            for (final Map.Entry<String, JsonNode> member : object.properties()) {
                final String name = member.getKey();
                final String memberAt = at + "/" + token(name);
                if (!PROPERTY_NAME.matcher(name).matches()) {
                    throw new Rejection("invalid_property_name", memberAt,
                            "A property name is 1 to 64 characters: a letter or _, then letters, digits and _.");
                }
                final String path = prefix + name;
                final JsonNode value = member.getValue();
                if (value.isObject()) {
                    if (depth == MAX_DEPTH) {
                        throw new Rejection("nesting_too_deep", memberAt,
                                "Properties nest at most " + MAX_DEPTH + " levels.");
                    }
                    flatten(value, path + ".", memberAt, depth + 1);
                    continue;
                }
                if (value.isArray()) {
                    arrays.put(path, array(value, path, memberAt));
                } else if (value.isString()) {
                    strings.put(path, truncated(value.asString(), memberAt));
                    types.put(path, "string");
                } else if (value.isNumber()) {
                    numbers.put(path, number(value, memberAt));
                    types.put(path, isInteger(value.decimalValue()) ? "integer" : "decimal");
                } else if (value.isBoolean()) {
                    booleans.put(path, value.booleanValue());
                    types.put(path, "boolean");
                } else {
                    nulls.add(path);
                    types.put(path, "null");
                }
                if (strings.size() + numbers.size() + booleans.size() + arrays.size() + nulls.size()
                        > MAX_PROPERTIES) {
                    throw new Rejection("property_limit_exceeded", pointer("properties"),
                            "An event has at most " + MAX_PROPERTIES + " properties after flattening.");
                }
            }
        }

        private double number(final JsonNode value, final String at) {
            final BigDecimal decimal = value.decimalValue();
            final double number = decimal.doubleValue();
            if ((isInteger(decimal) && !fitsInLong(decimal)) || Double.isInfinite(number)) {
                throw new Rejection("number_out_of_range", at,
                        "Integers must fit in a signed 64-bit integer, and numbers in a double.");
            }
            return number;
        }

        private List<String> array(final JsonNode array, final String path, final String at) {
            final String detail = "An array has at most " + MAX_ARRAY_ITEMS
                    + " items, all strings, all numbers or all booleans.";
            if (array.size() > MAX_ARRAY_ITEMS) {
                throw new Rejection("invalid_array", at, detail);
            }
            final List<String> items = new ArrayList<>(array.size());
            String type = "string[]";
            for (int i = 0; i < array.size(); i++) {
                final JsonNode first = array.get(0);
                final JsonNode item = array.get(i);
                final String itemAt = at + "/" + i;
                if (item.isString() && first.isString()) {
                    items.add(truncated(item.asString(), itemAt));
                } else if (item.isNumber() && first.isNumber()) {
                    final BigDecimal decimal = item.decimalValue();
                    if ((isInteger(decimal) && !fitsInLong(decimal)) || Double.isInfinite(decimal.doubleValue())) {
                        throw new Rejection("invalid_array", itemAt, detail);
                    }
                    items.add(isInteger(decimal) ? decimal.toBigIntegerExact().toString() : decimal.toString());
                    type = isInteger(decimal) && !"decimal[]".equals(type) ? "integer[]" : "decimal[]";
                } else if (item.isBoolean() && first.isBoolean()) {
                    items.add(Boolean.toString(item.booleanValue()));
                    type = "boolean[]";
                } else {
                    throw new Rejection("invalid_array", itemAt, detail);
                }
            }
            types.put(path, type);
            return items;
        }

        /** The value cut to {@link #MAX_STRING_CHARS} characters (code points), with a warning if it was cut. */
        private String truncated(final String value, final String at) {
            if (value.length() <= MAX_STRING_CHARS
                    || value.codePointCount(0, value.length()) <= MAX_STRING_CHARS) {
                return value;
            }
            warnings.add(new EventIssueDTO(index, eventId, "value_truncated", at,
                    "The value was cut to " + MAX_STRING_CHARS + " characters."));
            return value.substring(0, value.offsetByCodePoints(0, MAX_STRING_CHARS));
        }
    }

    private static boolean isInteger(final BigDecimal value) {
        return value.signum() == 0 || value.stripTrailingZeros().scale() <= 0;
    }

    private static boolean fitsInLong(final BigDecimal value) {
        return value.compareTo(LONG_MIN) >= 0 && value.compareTo(LONG_MAX) <= 0;
    }

    /** A literal that {@link #isIpAddress} accepted, as an address; never looked up. */
    private static InetAddress address(final String literal) {
        try {
            return InetAddress.getByName(literal);
        } catch (final UnknownHostException exception) {
            throw new IllegalStateException("Not an IP address literal", exception);
        }
    }

    /** An IPv4 address in dotted-quad form or an IPv6 address; never resolves a host name. */
    private static boolean isIpAddress(final String value) {
        if (IPV4.matcher(value).matches()) {
            return true;
        }
        if (!value.contains(":") || !IPV6_CHARACTERS.matcher(value).matches()) {
            return false;
        }
        try {
            // With a colon and only hex digits, colons and dots, this is parsed as a literal, never looked up.
            InetAddress.getByName(value);
            return true;
        } catch (final UnknownHostException exception) {
            return false;
        }
    }

    /** A broken rule: ends the checks of an event. */
    private static final class Rejection extends RuntimeException {

        @Serial
        private static final long serialVersionUID = 1L;

        private final String code;

        private final String pointer;

        private final String detail;

        private Rejection(final String code, final String pointer, final String detail) {
            super(code, null, false, false);
            this.code = code;
            this.pointer = pointer;
            this.detail = detail;
        }
    }
}

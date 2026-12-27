package com.openmetrics.imports;

import com.openmetrics.ingest.EventImports;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLEncoder;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Reads a Google Analytics 4 BigQuery export as newline-delimited JSON, one event per line, as
 * {@code bq extract --destination_format NEWLINE_DELIMITED_JSON} writes the {@code events_*} tables.
 *
 * <ul>
 *   <li>{@code page_view} becomes {@code pageview}; other names stay. Events GA4 adds for its own bookkeeping
 *       ({@link #SKIPPED}) and events without {@code user_pseudo_id} (sent without consent) are skipped.</li>
 *   <li>The page and referrer come from the {@code page_location} and {@code page_referrer} parameters. When the page
 *       has no UTM parameters, those of {@code collected_traffic_source} are added to it.</li>
 *   <li>Revenue: {@code ecommerce.purchase_revenue} of a {@code purchase}, or the {@code value} parameter, with the
 *       {@code currency} parameter.</li>
 *   <li>Other event parameters become custom properties, at most 50 per event; GA4's own ({@link #INTERNAL}) are left
 *       out.</li>
 *   <li>Location from {@code geo} (country names become ISO codes), device from {@code device}.</li>
 * </ul>
 */
final class Ga4Rows implements ImportRows.Reader {

    /** Events GA4 records for its own bookkeeping, which tracked data has no counterpart of. */
    static final Set<String> SKIPPED = Set.of("session_start", "first_visit", "user_engagement", "first_open",
            "app_remove", "os_update", "app_update", "screen_view");

    /** Parameters GA4 sets itself, which are not custom properties. */
    static final Set<String> INTERNAL = Set.of("page_location", "page_referrer", "ga_session_id",
            "ga_session_number", "engagement_time_msec", "session_engaged", "engaged_session_event", "entrances",
            "ignore_referrer", "batch_page_id", "batch_ordering_id", "debug_mode", "value", "currency", "source",
            "medium", "campaign", "term", "content", "gclid", "dclid", "srsltid", "synthetic_bundle",
            "firebase_conversion", "percent_scrolled", "unique_search_term");

    /** The most properties of an event (the tracking protocol's limit). */
    static final int MAX_PROPERTIES = 50;

    /** The longest line, so that a file without line breaks cannot fill the memory. */
    static final int MAX_LINE_CHARS = 1_048_576;

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final Pattern MAJOR_VERSION = Pattern.compile("([0-9]{1,6})");

    private static final Pattern PROPERTY_NAME = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]{0,63}$");

    private static final Map<String, String> COUNTRIES = countries();

    @Override
    public void read(final InputStream in, final Consumer<ImportRows.Parsed> sink) throws IOException {
        final BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)), 65_536);
        long row = 0;
        try {
            for (String line = line(reader); line != null; line = line(reader)) {
                if (line.isBlank()) {
                    continue;
                }
                row++;
                sink.accept(parse(row, line));
            }
        } catch (final CharacterCodingException exception) {
            throw new ImportRows.UnreadableFileException("The file is not UTF-8 text.");
        }
    }

    /** One line of the file. */
    static ImportRows.Parsed parse(final long row, final String line) {
        final JsonNode event;
        try {
            event = JSON.readTree(line);
        } catch (final JacksonException exception) {
            return new ImportRows.Bad(row, null, "Not a JSON object; the file must have one event per line.");
        }
        if (!event.isObject()) {
            return new ImportRows.Bad(row, null, "Not a JSON object; the file must have one event per line.");
        }
        final String name = text(event, "event_name");
        if (name.isEmpty()) {
            return new ImportRows.Bad(row, "event_name", "Required.");
        }
        final Long micros = number(event.get("event_timestamp"));
        if (micros == null) {
            return new ImportRows.Bad(row, "event_timestamp", "Required, in microseconds since 1970.");
        }
        if (SKIPPED.contains(name) || text(event, "user_pseudo_id").isEmpty()) {
            return new ImportRows.Skipped(row);
        }
        final Map<String, JsonNode> parameters = parameters(event.get("event_params"));
        final JsonNode device = event.path("device");
        final JsonNode geo = event.path("geo");
        final String currency = parameterText(parameters.get("currency"));
        String amount = null;
        if (!currency.isEmpty()) {
            final JsonNode revenue = "purchase".equals(name) && event.path("ecommerce").has("purchase_revenue")
                    ? event.path("ecommerce").get("purchase_revenue") : parameterNumber(parameters.get("value"));
            amount = amount(revenue);
        }
        return new ImportRows.Event(row, new EventImports.Row("page_view".equals(name) ? "pageview" : name,
                url(parameterText(parameters.get("page_location")), event.path("collected_traffic_source")),
                nullIfEmpty(parameterText(parameters.get("page_referrer"))), Instant.EPOCH.plusNanos(micros * 1000),
                text(event, "user_pseudo_id"), amount, amount == null ? null : currency.toUpperCase(Locale.ROOT),
                properties(parameters), country(text(geo, "country")), notSet(text(geo, "region")),
                notSet(text(geo, "city")), notSet(text(device.path("web_info"), "browser")),
                major(text(device.path("web_info"), "browser_version")), os(text(device, "operating_system")),
                major(text(device, "operating_system_version")), deviceType(text(device, "category"))));
    }

    /** GA4's {@code event_params}: {@code [{"key": ..., "value": {"string_value": ...}}]}. */
    private static Map<String, JsonNode> parameters(final @Nullable JsonNode params) {
        final Map<String, JsonNode> parameters = new HashMap<>();
        if (params != null && params.isArray()) {
            for (final JsonNode param : params) {
                final String key = text(param, "key");
                if (!key.isEmpty() && param.path("value").isObject()) {
                    parameters.put(key, param.get("value"));
                }
            }
        }
        return parameters;
    }

    private static @Nullable ObjectNode properties(final Map<String, JsonNode> parameters) {
        final ObjectNode properties = JsonNodeFactory.instance.objectNode();
        parameters.keySet().stream().filter(key -> !INTERNAL.contains(key) && PROPERTY_NAME.matcher(key).matches())
                .sorted().forEach(key -> {
                    if (properties.size() >= MAX_PROPERTIES) {
                        return;
                    }
                    final JsonNode value = parameters.get(key);
                    final JsonNode string = value.get("string_value");
                    final JsonNode number = parameterNumber(value);
                    if (string != null && !string.isNull()) {
                        properties.put(key, string.asString());
                    } else if (number != null) {
                        properties.set(key, number);
                    }
                });
        return properties.isEmpty() ? null : properties;
    }

    /** The page, with the UTM parameters of {@code collected_traffic_source} when it has none of its own. */
    private static @Nullable String url(final String location, final JsonNode traffic) {
        if (location.isEmpty() || location.contains("utm_source=")) {
            return nullIfEmpty(location);
        }
        final StringBuilder utm = new StringBuilder();
        appendUtm(utm, "utm_source", text(traffic, "manual_source"));
        appendUtm(utm, "utm_medium", text(traffic, "manual_medium"));
        appendUtm(utm, "utm_campaign", text(traffic, "manual_campaign_name"));
        appendUtm(utm, "utm_term", text(traffic, "manual_term"));
        appendUtm(utm, "utm_content", text(traffic, "manual_content"));
        if (utm.isEmpty()) {
            return location;
        }
        final int fragment = location.indexOf('#');
        final String page = fragment < 0 ? location : location.substring(0, fragment);
        return page + (page.contains("?") ? "&" : "?") + utm.substring(1);
    }

    private static void appendUtm(final StringBuilder utm, final String name, final String value) {
        if (!value.isEmpty() && !"(not set)".equals(value) && !"(direct)".equals(value) && !"(none)".equals(value)) {
            utm.append('&').append(name).append('=').append(URLEncoder.encode(value, StandardCharsets.UTF_8));
        }
    }

    /** An amount with at most 4 decimal places, as the tracking protocol takes it. */
    private static @Nullable String amount(final @Nullable JsonNode value) {
        if (value == null || value.isNull()) {
            return null;
        }
        try {
            final BigDecimal amount = value.isNumber() ? value.decimalValue() : new BigDecimal(value.asString());
            return amount.setScale(Math.min(Math.max(amount.scale(), 0), 4), RoundingMode.HALF_UP).toPlainString();
        } catch (final NumberFormatException exception) {
            return null;
        }
    }

    private static String parameterText(final @Nullable JsonNode value) {
        if (value == null) {
            return "";
        }
        final JsonNode string = value.get("string_value");
        return string == null || string.isNull() ? "" : string.asString();
    }

    /** The number of a parameter: {@code int_value}, {@code double_value} or {@code float_value}. */
    private static @Nullable JsonNode parameterNumber(final @Nullable JsonNode value) {
        if (value == null) {
            return null;
        }
        for (final String member : new String[] {"int_value", "double_value", "float_value"}) {
            final JsonNode number = value.get(member);
            if (number == null || number.isNull()) {
                continue;
            }
            if (number.isNumber()) {
                return number;
            }
            try {
                return JsonNodeFactory.instance.numberNode(new BigDecimal(number.asString()));
            } catch (final NumberFormatException exception) {
                return null;
            }
        }
        return null;
    }

    /** BigQuery writes INT64 values as JSON strings; numbers are read too. */
    private static @Nullable Long number(final @Nullable JsonNode value) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (value.isIntegralNumber()) {
            return value.asLong();
        }
        try {
            return Long.parseLong(value.asString());
        } catch (final NumberFormatException exception) {
            return null;
        }
    }

    private static String text(final JsonNode node, final String member) {
        final JsonNode value = node.get(member);
        return value == null || value.isNull() || value.isContainer() ? "" : value.asString().strip();
    }

    private static String notSet(final String value) {
        return "(not set)".equals(value) ? "" : value;
    }

    private static String country(final String name) {
        return COUNTRIES.getOrDefault(notSet(name).toLowerCase(Locale.ROOT), "");
    }

    private static String major(final String version) {
        final Matcher matcher = MAJOR_VERSION.matcher(version);
        return matcher.find() ? matcher.group(1) : "";
    }

    /** GA4's operating systems in the names of tracked events. */
    private static String os(final String os) {
        return switch (notSet(os)) {
            case "Macintosh", "Mac OS", "Mac OS X" -> "macOS";
            case "Chrome OS" -> "ChromeOS";
            default -> notSet(os);
        };
    }

    private static String deviceType(final String category) {
        final String type = category.toLowerCase(Locale.ROOT);
        return EventImports.DEVICE_TYPES.contains(type) ? type : "";
    }

    private static @Nullable String nullIfEmpty(final String value) {
        return value.isEmpty() ? null : value;
    }

    /** English country names, as GA4 writes them, to ISO 3166-1 alpha-2 codes. */
    private static Map<String, String> countries() {
        final Map<String, String> countries = new HashMap<>();
        for (final String code : Locale.getISOCountries()) {
            countries.put(Locale.of("", code).getDisplayCountry(Locale.ENGLISH).toLowerCase(Locale.ROOT), code);
        }
        countries.putAll(Map.of("türkiye", "TR", "turkey", "TR", "czechia", "CZ", "czech republic", "CZ",
                "hong kong", "HK", "macao", "MO", "macau", "MO", "myanmar (burma)", "MM", "côte d’ivoire", "CI",
                "russia", "RU"));
        countries.putAll(Map.of("south korea", "KR", "vietnam", "VN", "united states", "US", "united kingdom", "GB",
                "congo - kinshasa", "CD", "congo - brazzaville", "CG", "palestine", "PS", "north macedonia", "MK",
                "taiwan", "TW", "bosnia & herzegovina", "BA"));
        return Map.copyOf(countries);
    }

    /** The next line without its line break, or {@code null} at the end. */
    private static @Nullable String line(final BufferedReader reader) throws IOException {
        final StringBuilder line = new StringBuilder();
        int c = reader.read();
        if (c == -1) {
            return null;
        }
        while (c != -1 && c != '\n') {
            if (line.length() >= MAX_LINE_CHARS) {
                throw new ImportRows.UnreadableFileException("A line is longer than " + MAX_LINE_CHARS
                        + " characters; the file must have one event per line.");
            }
            line.append((char) c);
            c = reader.read();
        }
        final int last = line.length() - 1;
        if (last >= 0 && line.charAt(last) == '\r') {
            line.setLength(last);
        }
        return line.toString();
    }
}

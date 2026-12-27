package com.openmetrics.ingest;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Turns the rows of imported files into rows of the {@code events} table (Phase 4, #345, ARCHITECTURE.md P7), with
 * the checks and the normalisation of tracked events: the same rules for names, URLs, revenue and properties
 * ({@link EventValidator}), the same page, referrer and UTM parsing ({@link PageUrls}) and channels
 * ({@link Channels}). The Imports module maps each file format to a {@link Row}; this class owns everything about the
 * events table.
 *
 * <p>An imported event differs from a tracked one in four ways: its time comes from the file, so it may lie far in
 * the past; it is received at that time too, so usage metering and the installation check never count it as new;
 * its visitor ID is a hash of the file's visitor key and the local date, so visitors stay apart across days as with
 * the daily salt; and it carries its import's ID in {@code import_id}.
 */
public final class EventImports {

    /** The columns of {@code events} (and {@code import_staging}) that {@link Mapped#values()} fills, in order. */
    public static final String COLUMNS = "site_id, environment, local_date, timestamp, received_at, event_id, name,"
            + " visitor_id, hostname, pathname, referrer_host, referrer_path, channel, utm_source, utm_medium,"
            + " utm_campaign, utm_term, utm_content, country_code, region, city, browser, browser_version, os,"
            + " os_version, device_type, props_string, props_number, props_bool, props_array, props_null,"
            + " revenue_amount, revenue_currency, schema_version, validation_status, is_bot, ingest_version, import_id";

    /** The device types of the events table. */
    public static final Set<String> DEVICE_TYPES = Set.of("desktop", "mobile", "tablet");

    private static final int MAX_AGENT_CHARS = 64;

    private static final int MAX_VISITOR_KEY_CHARS = 256;

    private static final Pattern COUNTRY = Pattern.compile("^[A-Z]{2}$");

    private static final Pattern VERSION = Pattern.compile("^[0-9]{1,6}$");

    private EventImports() {
    }

    /**
     * Where the rows go.
     *
     * @param importId the import, stored in {@code import_id}
     * @param siteId the site
     * @param environment the environment
     * @param zone the site's timezone, for the local date
     * @param hostnames the site's hostnames, so that its own pages are not referrals
     * @param source {@code ga4} or {@code csv}, stored as the ingest version {@code import-<source>}
     */
    public record Target(UUID importId, UUID siteId, String environment, ZoneId zone, Set<String> hostnames,
            String source) {

        /** Checks that no value is null, and copies the hostnames. */
        public Target {
            Objects.requireNonNull(importId, "importId must not be null");
            Objects.requireNonNull(siteId, "siteId must not be null");
            Objects.requireNonNull(environment, "environment must not be null");
            Objects.requireNonNull(zone, "zone must not be null");
            hostnames = Set.copyOf(hostnames);
            Objects.requireNonNull(source, "source must not be null");
        }
    }

    /**
     * One event of a file, as its format describes it. Empty text means unknown.
     *
     * @param name the event's name, such as {@code pageview}
     * @param url the page's full URL; required for pageviews
     * @param referrer the referrer's full URL
     * @param timestamp when it happened
     * @param visitorKey whatever identifies the visitor in the file, such as GA4's {@code user_pseudo_id}
     * @param revenueAmount a decimal with at most 4 decimal places, or {@code null}
     * @param revenueCurrency an ISO 4217 code, with an amount
     * @param properties a JSON object of custom properties, or {@code null}
     * @param countryCode an ISO 3166-1 alpha-2 code
     * @param region the region's name
     * @param city the city's name
     * @param browser the browser's name, such as {@code Chrome}
     * @param browserVersion its major version, digits only
     * @param os the operating system, such as {@code macOS}
     * @param osVersion its major version, digits only
     * @param deviceType {@code desktop}, {@code mobile} or {@code tablet}
     */
    public record Row(String name, @Nullable String url, @Nullable String referrer, Instant timestamp,
            String visitorKey, @Nullable String revenueAmount, @Nullable String revenueCurrency,
            @Nullable JsonNode properties, String countryCode, String region, String city, String browser,
            String browserVersion, String os, String osVersion, String deviceType) {

        /** Checks that no required value is null. */
        public Row {
            Objects.requireNonNull(name, "name must not be null");
            Objects.requireNonNull(timestamp, "timestamp must not be null");
            Objects.requireNonNull(visitorKey, "visitorKey must not be null");
            Objects.requireNonNull(countryCode, "countryCode must not be null");
            Objects.requireNonNull(region, "region must not be null");
            Objects.requireNonNull(city, "city must not be null");
            Objects.requireNonNull(browser, "browser must not be null");
            Objects.requireNonNull(browserVersion, "browserVersion must not be null");
            Objects.requireNonNull(os, "os must not be null");
            Objects.requireNonNull(osVersion, "osVersion must not be null");
            Objects.requireNonNull(deviceType, "deviceType must not be null");
        }
    }

    /** The outcome of mapping one row. */
    public sealed interface Result {
    }

    /**
     * The row is valid.
     *
     * @param localDate its local date in the site's timezone
     * @param values the values of {@link #COLUMNS}, in order
     */
    public record Mapped(LocalDate localDate, Object[] values) implements Result {

        /** Checks that no value is null. */
        public Mapped {
            Objects.requireNonNull(localDate, "localDate must not be null");
            Objects.requireNonNull(values, "values must not be null");
        }
    }

    /**
     * The row cannot be imported.
     *
     * @param field the field at fault, in the terms of the CSV format, or {@code null} for the whole row
     * @param message why, without the value
     */
    public record Refused(@Nullable String field, String message) implements Result {

        /** Checks that the message is not null. */
        public Refused {
            Objects.requireNonNull(message, "message must not be null");
        }
    }

    /**
     * Maps one row.
     *
     * @param target where the row goes
     * @param row the row
     * @return the values for the events table, or why the row cannot be imported
     */
    public static Result map(final Target target, final Row row) {
        Objects.requireNonNull(target, "target must not be null");
        Objects.requireNonNull(row, "row must not be null");
        if (row.visitorKey().isBlank()) {
            return new Refused("visitor_id", "Required.");
        }
        if (row.visitorKey().length() > MAX_VISITOR_KEY_CHARS) {
            return new Refused("visitor_id", "At most " + MAX_VISITOR_KEY_CHARS + " characters.");
        }
        final String country = row.countryCode().toUpperCase(Locale.ROOT);
        if (!country.isEmpty() && !COUNTRY.matcher(country).matches()) {
            return new Refused("country_code", "Must be a two-letter ISO 3166-1 code, such as DE.");
        }
        final String deviceType = row.deviceType().toLowerCase(Locale.ROOT);
        if (!deviceType.isEmpty() && !DEVICE_TYPES.contains(deviceType)) {
            return new Refused("device_type", "Must be desktop, mobile or tablet.");
        }
        if ((row.revenueAmount() == null) != (row.revenueCurrency() == null)) {
            return new Refused(row.revenueAmount() == null ? "revenue_amount" : "revenue_currency",
                    "revenue_amount and revenue_currency go together.");
        }
        final EventValidator.Result result = EventValidator.validate(event(row), 0, row.timestamp());
        if (result instanceof EventValidator.Result.Rejected(final EventIssueDTO issue)) {
            return new Refused(field(issue.pointer()), issue.detail() == null ? "Invalid." : issue.detail());
        }
        final ValidatedEvent event = ((EventValidator.Result.Accepted) result).event();
        final LocalDate localDate = LocalDate.ofInstant(row.timestamp(), target.zone());
        final PageUrls.Page page = PageUrls.page(event.url());
        final PageUrls.Referrer referrer = PageUrls.referrer(event.referrer());
        final ValidatedEvent.Properties properties = event.properties();
        final ValidatedEvent.Revenue revenue = event.revenue();
        return new Mapped(localDate, new Object[] {
            target.siteId(), target.environment(), localDate, row.timestamp(), row.timestamp(), event.eventId(),
            event.name(), visitorId(target.siteId(), localDate, row.visitorKey()), page.hostname(), page.pathname(),
            referrer.host(), referrer.path(), Channels.classify(page.utm(), referrer.host(), target.hostnames()),
            page.utm().source(), page.utm().medium(), page.utm().campaign(), page.utm().term(), page.utm().content(),
            country, PageUrls.truncate(row.region().strip(), Locations.MAX_NAME_LENGTH),
            PageUrls.truncate(row.city().strip(), Locations.MAX_NAME_LENGTH),
            PageUrls.truncate(row.browser().strip(), MAX_AGENT_CHARS), version(row.browserVersion()),
            PageUrls.truncate(row.os().strip(), MAX_AGENT_CHARS), version(row.osVersion()), deviceType,
            properties.strings(), properties.numbers(), properties.booleans(), properties.arrays(), properties.nulls(),
            revenue == null ? null : revenue.amount(), revenue == null ? "" : revenue.currency(),
            event.schemaVersion(), event.validationStatus(), false, "import-" + target.source(), target.importId()
        });
    }

    /** The row as a tracked event, without a timestamp: the validator then takes the row's time as received. */
    private static ObjectNode event(final Row row) {
        final ObjectNode event = JsonNodeFactory.instance.objectNode();
        event.put("event_id", uuidV7(row.timestamp()).toString());
        event.put("name", row.name());
        if (row.url() != null && !row.url().isEmpty()) {
            event.put("url", row.url());
        }
        if (row.referrer() != null && !row.referrer().isEmpty()) {
            event.put("referrer", row.referrer());
        }
        if (row.revenueAmount() != null && row.revenueCurrency() != null) {
            final ObjectNode revenue = event.putObject("revenue");
            revenue.put("amount", row.revenueAmount());
            revenue.put("currency", row.revenueCurrency());
        }
        if (row.properties() != null) {
            event.set("properties", row.properties());
        }
        return event;
    }

    /** A validator pointer such as {@code /events/0/revenue/amount} in the terms of the CSV format. */
    private static @Nullable String field(final @Nullable String pointer) {
        if (pointer == null) {
            return null;
        }
        final String path = pointer.replaceFirst("^/events/0/?", "");
        if (path.isEmpty()) {
            return null;
        }
        if (path.startsWith("revenue/")) {
            return "revenue_" + path.substring("revenue/".length());
        }
        if (path.startsWith("revenue")) {
            return "revenue_amount";
        }
        final int slash = path.indexOf('/');
        return slash < 0 ? path : path.substring(0, slash);
    }

    private static String version(final String version) {
        final String digits = version.strip();
        return VERSION.matcher(digits).matches() ? digits : "";
    }

    /** The first 64 bits of SHA-256 over the site, the local date and the visitor key, unsigned. */
    static BigInteger visitorId(final UUID siteId, final LocalDate localDate, final String visitorKey) {
        try {
            final byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest((siteId + "|" + localDate + "|" + visitorKey).getBytes(StandardCharsets.UTF_8));
            long value = 0;
            for (int i = 0; i < Long.BYTES; i++) {
                value = (value << Byte.SIZE) | (hash[i] & 0xff);
            }
            return new BigInteger(Long.toUnsignedString(value));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is part of every JVM", exception);
        }
    }

    /** A UUIDv7 with the event's time (RFC 9562). */
    static UUID uuidV7(final Instant time) {
        final ThreadLocalRandom random = ThreadLocalRandom.current();
        final long millis = Math.max(0, time.toEpochMilli()) & 0xFFFF_FFFF_FFFFL;
        final long high = (millis << 16) | 0x7000L | (random.nextLong() & 0x0FFFL);
        final long low = (random.nextLong() & 0x3FFF_FFFF_FFFF_FFFFL) | 0x8000_0000_0000_0000L;
        return new UUID(high, low);
    }
}

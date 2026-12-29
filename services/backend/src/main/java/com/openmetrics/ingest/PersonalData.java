package com.openmetrics.ingest;

import java.math.BigInteger;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Finds string values that look like personal data (docs/ARCHITECTURE.md feature D11): an email address, a phone
 * number written in international ({@code +49 30 1234567}) or grouped ({@code (030) 1234-5678}) form, a payment card
 * number that passes the Luhn check, an IBAN with a valid checksum, or an IPv4 address. Plain digit strings are not
 * taken for phone numbers, since they are usually IDs.
 *
 * <p>The checks look for such data anywhere in a value, so {@code "Contact ada@example.com"} is found too. They are
 * heuristics: they warn about likely mistakes, they do not prove that a value is or is not personal data.
 */
final class PersonalData {

    /** A kind of personal data, with how a detail names it. */
    enum Kind {

        /** An email address. */
        EMAIL("an email address"),

        /** A phone number. */
        PHONE("a phone number"),

        /** A payment card number. */
        PAYMENT_CARD("a payment card number"),

        /** An IBAN. */
        IBAN("an IBAN"),

        /** An IPv4 address. */
        IP_ADDRESS("an IP address");

        private final String description;

        Kind(final String description) {
            this.description = description;
        }

        /** How a detail names the kind, for example {@code an email address}. */
        String description() {
            return description;
        }
    }

    private static final Pattern EMAIL = Pattern.compile(
            "[A-Za-z0-9._%+-]+@[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?)*"
                    + "\\.[A-Za-z]{2,}");

    /** {@code +} and 7 to 15 digits, with optional single spaces, dots, dashes or a parenthesised group. */
    private static final Pattern INTERNATIONAL_PHONE = Pattern.compile(
            "(?<![\\w+])\\+\\d(?:[ .-]?\\(?\\d\\)?){6,14}(?!\\w)");

    /**
     * A parenthesised area code, or at least three groups of digits joined by spaces, dots or dashes. Not when a dash
     * joins the groups to letters or digits around them: the middle of a UUID such as
     * {@code 01a2b46b-0574-7967-8657-cb86b4f645ce} is an ID, not a phone number.
     */
    private static final Pattern GROUPED_PHONE = Pattern.compile(
            "(?<![\\w.])(?<!\\w-)(?:\\(\\d{2,5}\\)[ .-]?\\d{3,4}[ .-]?\\d{3,5}|\\d{2,5}[ .-]\\d{3,4}[ .-]\\d{3,5})"
                    + "(?![\\w.])(?!-\\w)");

    /** 13 to 19 digits, optionally in groups joined by single spaces or dashes. */
    private static final Pattern CARD = Pattern.compile("(?<![\\w-])\\d(?:[ -]?\\d){12,18}(?![\\w-])");

    /** Two letters, two check digits and 11 to 30 letters or digits, optionally in groups of four. */
    private static final Pattern IBAN = Pattern.compile(
            "(?<![A-Za-z0-9])[A-Z]{2}\\d{2}(?: ?[A-Z0-9]){11,30}(?![A-Za-z0-9])");

    private static final Pattern IPV4 = Pattern.compile(
            "(?<![\\w.])(?:(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(?![\\w.])");

    private static final BigInteger NINETY_SEVEN = BigInteger.valueOf(97);

    private PersonalData() {
    }

    /**
     * Returns the kind of personal data a value seems to contain.
     *
     * @param value the value
     * @return the first kind found, checked in the order of {@link Kind}; empty if none
     */
    static Optional<Kind> find(final String value) {
        Objects.requireNonNull(value, "value must not be null");
        if (EMAIL.matcher(value).find()) {
            return Optional.of(Kind.EMAIL);
        }
        // Card numbers and IBANs before phone numbers, which their digit groups can look like.
        if (matches(CARD, value, PersonalData::luhn)) {
            return Optional.of(Kind.PAYMENT_CARD);
        }
        if (matches(IBAN, value, PersonalData::ibanChecksum)) {
            return Optional.of(Kind.IBAN);
        }
        if (INTERNATIONAL_PHONE.matcher(value).find() || GROUPED_PHONE.matcher(value).find()) {
            return Optional.of(Kind.PHONE);
        }
        if (IPV4.matcher(value).find()) {
            return Optional.of(Kind.IP_ADDRESS);
        }
        return Optional.empty();
    }

    /**
     * Returns the properties whose string values, or string array elements, seem to contain personal data.
     *
     * @param properties an event's properties
     * @return the kind found per property path, sorted by path
     */
    static Map<String, Kind> find(final ValidatedEvent.Properties properties) {
        Objects.requireNonNull(properties, "properties must not be null");
        final Map<String, Kind> found = new TreeMap<>();
        properties.strings().forEach((path, value) -> find(value).ifPresent(kind -> found.put(path, kind)));
        properties.arrays().forEach((path, items) -> {
            if ("string[]".equals(properties.types().get(path))) {
                items.stream().map(PersonalData::find).flatMap(Optional::stream).findFirst()
                        .ifPresent(kind -> found.put(path, kind));
            }
        });
        return found;
    }

    /**
     * A part of an event's page or referrer URL that is stored and seems to contain personal data.
     *
     * @param member the event member it comes from: {@code url} or {@code referrer}
     * @param part how a detail names the part, for example {@code path} or {@code utm_term}
     * @param kind the kind found
     */
    record UrlFinding(String member, String part, Kind kind) {

        /** Checks that no value is null. */
        UrlFinding {
            Objects.requireNonNull(member, "member must not be null");
            Objects.requireNonNull(part, "part must not be null");
            Objects.requireNonNull(kind, "kind must not be null");
        }
    }

    /**
     * Returns the stored parts of an event's URLs ({@link PageUrls}) that seem to contain personal data: the page's
     * path and UTM values, and the referrer's path. The rest of the query strings is never stored. Paths are also
     * checked percent-decoded, so {@code /u/ada%40example.com} is found.
     *
     * @param url the event's {@code url}, or {@code null}
     * @param referrer the event's {@code referrer}, or {@code null}
     * @return the findings, page parts first
     */
    static List<UrlFinding> find(final @Nullable String url, final @Nullable String referrer) {
        final List<UrlFinding> found = new ArrayList<>();
        final PageUrls.Page page = PageUrls.page(url);
        findInPath(page.pathname()).ifPresent(kind -> found.add(new UrlFinding("url", "path", kind)));
        final PageUrls.Utm utm = page.utm();
        final Map<String, String> utmValues = new LinkedHashMap<>();
        utmValues.put("utm_source", utm.source());
        utmValues.put("utm_medium", utm.medium());
        utmValues.put("utm_campaign", utm.campaign());
        utmValues.put("utm_term", utm.term());
        utmValues.put("utm_content", utm.content());
        utmValues.forEach((name, value) -> find(value).ifPresent(kind -> found.add(new UrlFinding("url", name, kind))));
        findInPath(PageUrls.referrer(referrer).path())
                .ifPresent(kind -> found.add(new UrlFinding("referrer", "path", kind)));
        return found;
    }

    /** The kind of personal data a path seems to contain, as sent or percent-decoded. */
    private static Optional<Kind> findInPath(final String path) {
        final Optional<Kind> sent = find(path);
        if (sent.isPresent() || path.indexOf('%') < 0) {
            return sent;
        }
        try {
            return find(URLDecoder.decode(path.replace("+", "%2B"), StandardCharsets.UTF_8));
        } catch (final IllegalArgumentException malformed) {
            return Optional.empty();
        }
    }

    private interface Check {

        boolean passes(String digits);
    }

    /** Whether one of the pattern's matches, without its separators, passes the check. */
    private static boolean matches(final Pattern pattern, final String value, final Check check) {
        final Matcher matcher = pattern.matcher(value);
        while (matcher.find()) {
            if (check.passes(matcher.group().replaceAll("[ -]", ""))) {
                return true;
            }
        }
        return false;
    }

    /** The Luhn check of payment card numbers. */
    static boolean luhn(final String digits) {
        int sum = 0;
        boolean twice = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int digit = digits.charAt(i) - '0';
            if (twice) {
                digit *= 2;
                if (digit > 9) {
                    digit -= 9;
                }
            }
            sum += digit;
            twice = !twice;
        }
        return sum % 10 == 0;
    }

    /** The ISO 13616 checksum: the first four characters moved to the end, letters as numbers, modulo 97 is 1. */
    static boolean ibanChecksum(final String iban) {
        final String rearranged = iban.substring(4) + iban.substring(0, 4);
        final StringBuilder number = new StringBuilder(rearranged.length() * 2);
        for (final char character : rearranged.toCharArray()) {
            number.append(Character.isDigit(character) ? String.valueOf(character)
                    : String.valueOf(character - 'A' + 10));
        }
        return new BigInteger(number.toString()).mod(NINETY_SEVEN).intValue() == 1;
    }
}

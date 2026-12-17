package com.openmetrics.ingest;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Splits the page and referrer URLs of an event into what is stored (docs/ARCHITECTURE.md, sections 8.2 and 15.1):
 * hostname, path and the five UTM parameters. Every other part of the query string, and the fragment, is dropped,
 * because query strings often carry personal data (email addresses, tokens, search terms).
 *
 * <p>URLs are read as text, like {@link Hostnames}, so URLs that browsers send but {@link java.net.URI} refuses still
 * have a path. The path is kept as sent (not decoded) and cut to {@value #MAX_LENGTH} characters; UTM values are
 * decoded, trimmed and cut to {@value #MAX_UTM_LENGTH} characters.
 */
final class PageUrls {

    /** The longest path stored. */
    static final int MAX_LENGTH = 1024;

    /** The longest UTM value stored. */
    static final int MAX_UTM_LENGTH = 256;

    /**
     * The campaign parameters of a page URL; each is empty when the URL does not have it.
     *
     * @param source {@code utm_source}
     * @param medium {@code utm_medium}
     * @param campaign {@code utm_campaign}
     * @param term {@code utm_term}
     * @param content {@code utm_content}
     */
    record Utm(String source, String medium, String campaign, String term, String content) {

        /** No campaign parameters. */
        static final Utm NONE = new Utm("", "", "", "", "");

        Utm {
            Objects.requireNonNull(source, "source must not be null");
            Objects.requireNonNull(medium, "medium must not be null");
            Objects.requireNonNull(campaign, "campaign must not be null");
            Objects.requireNonNull(term, "term must not be null");
            Objects.requireNonNull(content, "content must not be null");
        }
    }

    /**
     * What is stored of a page URL.
     *
     * @param hostname the hostname, lowercase; empty without URL
     * @param pathname the path without query string and fragment, {@code /} at least; empty without URL
     * @param utm the campaign parameters
     */
    record Page(String hostname, String pathname, Utm utm) {

        /** An event without URL. */
        static final Page NONE = new Page("", "", Utm.NONE);
    }

    /**
     * What is stored of a referrer.
     *
     * @param host the referring hostname, lowercase, or for an Android app ({@code android-app://}) its package name;
     *     empty without referrer
     * @param path the referring path without query string and fragment; empty for apps and without referrer
     */
    record Referrer(String host, String path) {

        /** No referrer. */
        static final Referrer NONE = new Referrer("", "");
    }

    private PageUrls() {
    }

    /**
     * Splits a page URL.
     *
     * @param url the event's {@code url}, or {@code null}
     * @return its hostname, path and campaign parameters
     */
    static Page page(final @Nullable String url) {
        if (url == null) {
            return Page.NONE;
        }
        return new Page(Hostnames.hostname(url).orElse(""), path(url), utm(url));
    }

    /**
     * Splits a referrer.
     *
     * @param referrer the event's {@code referrer}, or {@code null}
     * @return its host and path
     */
    static Referrer referrer(final @Nullable String referrer) {
        if (referrer == null) {
            return Referrer.NONE;
        }
        final String lower = referrer.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            final String host = Hostnames.hostname(referrer).orElse("");
            return host.isEmpty() ? Referrer.NONE : new Referrer(host, path(referrer));
        }
        if (lower.startsWith("android-app://")) {
            final String rest = lower.substring("android-app://".length());
            final String app = rest.split("[/?#]", 2)[0];
            return app.matches("[a-z0-9_.]{1,253}") ? new Referrer(app, "") : Referrer.NONE;
        }
        return Referrer.NONE;
    }

    /** The path of an absolute URL: from the end of the authority to the query string or fragment. */
    private static String path(final String url) {
        final int scheme = url.indexOf("://");
        int start = scheme < 0 ? 0 : scheme + 3;
        while (start < url.length() && "/?#\\".indexOf(url.charAt(start)) < 0) {
            start++;
        }
        int end = start;
        while (end < url.length() && url.charAt(end) != '?' && url.charAt(end) != '#') {
            end++;
        }
        final String path = url.substring(start, end);
        return truncate(path.isEmpty() ? "/" : path, MAX_LENGTH);
    }

    /** The UTM parameters of the query string; the first occurrence of each counts. */
    private static Utm utm(final String url) {
        final int hash = url.indexOf('#');
        final int end = hash < 0 ? url.length() : hash;
        final int question = url.indexOf('?');
        if (question < 0 || question > end) {
            return Utm.NONE;
        }
        final String query = url.substring(question + 1, end);
        final String[] values = new String[5];
        for (final String parameter : query.split("&")) {
            final int equals = parameter.indexOf('=');
            final String rawName = equals < 0 ? parameter : parameter.substring(0, equals);
            final String name = decode(rawName).toLowerCase(Locale.ROOT);
            final int slot = switch (name) {
                case "utm_source" -> 0;
                case "utm_medium" -> 1;
                case "utm_campaign" -> 2;
                case "utm_term" -> 3;
                case "utm_content" -> 4;
                default -> -1;
            };
            if (slot >= 0 && values[slot] == null && equals >= 0) {
                values[slot] = truncate(decode(parameter.substring(equals + 1)).strip(), MAX_UTM_LENGTH);
            }
        }
        return new Utm(orEmpty(values[0]), orEmpty(values[1]), orEmpty(values[2]), orEmpty(values[3]),
                orEmpty(values[4]));
    }

    /** Decodes {@code application/x-www-form-urlencoded} text; malformed escapes are kept as sent. */
    private static String decode(final String text) {
        try {
            return URLDecoder.decode(text, StandardCharsets.UTF_8);
        } catch (final IllegalArgumentException exception) {
            return text;
        }
    }

    private static String orEmpty(final @Nullable String value) {
        return value == null ? "" : value;
    }

    /** Cuts text to a number of code points, never inside a surrogate pair. */
    static String truncate(final String text, final int maxCodePoints) {
        if (text.codePointCount(0, text.length()) <= maxCodePoints) {
            return text;
        }
        return text.substring(0, text.offsetByCodePoints(0, maxCodePoints));
    }
}

package com.openmetrics.ingest;

import java.net.IDN;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Compares the hostname of a URL with a site's allowed hostnames (docs/ARCHITECTURE.md, section 7.7; contracts/
 * openapi.yaml, {@code HostnameValue}). Matching is exact and ignores case, the port, user info and a trailing dot:
 * {@code example.com} does not allow {@code www.example.com}. Internationalized names are compared in their ASCII
 * form ({@code xn--...}), the form in which hostnames are stored.
 */
final class Hostnames {

    private Hostnames() {
    }

    /**
     * Returns whether the URL's hostname is one of the allowed hostnames.
     *
     * @param url an absolute URL, for example the {@code url} of an event or an {@code Origin} header
     * @param allowed the allowed hostnames, lowercase
     * @return {@code true} if the URL has a hostname and it is allowed
     */
    static boolean isAllowed(final String url, final Set<String> allowed) {
        Objects.requireNonNull(allowed, "allowed must not be null");
        return hostname(url).map(allowed::contains).orElse(false);
    }

    /**
     * Returns the hostname of an absolute URL: lowercase, in ASCII form, without port, user info or trailing dot.
     * Read from the text, not with {@link java.net.URI}, so that URLs which browsers send but {@code URI} refuses
     * (for example with {@code |} or unencoded non-ASCII characters in the path) still have a hostname.
     *
     * @param url the URL
     * @return the hostname, or empty if the text has none
     */
    static Optional<String> hostname(final String url) {
        Objects.requireNonNull(url, "url must not be null");
        final int scheme = url.indexOf("://");
        if (scheme <= 0) {
            return Optional.empty();
        }
        final int start = scheme + 3;
        int end = start;
        // Browsers treat a backslash in http(s) URLs as a slash.
        while (end < url.length() && "/?#\\".indexOf(url.charAt(end)) < 0) {
            end++;
        }
        String host = url.substring(start, end);
        host = host.substring(host.lastIndexOf('@') + 1);
        if (host.startsWith("[")) {
            // An IPv6 address: never an allowed hostname.
            final int close = host.indexOf(']');
            return close < 0 ? Optional.empty() : Optional.of(host.substring(0, close + 1).toLowerCase(Locale.ROOT));
        }
        final int port = host.indexOf(':');
        if (port >= 0) {
            host = host.substring(0, port);
        }
        if (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }
        final @Nullable String ascii = ascii(host);
        return ascii == null || ascii.isEmpty() ? Optional.empty() : Optional.of(ascii.toLowerCase(Locale.ROOT));
    }

    private static @Nullable String ascii(final String host) {
        try {
            return IDN.toASCII(host, IDN.ALLOW_UNASSIGNED);
        } catch (final IllegalArgumentException exception) {
            return null;
        }
    }
}

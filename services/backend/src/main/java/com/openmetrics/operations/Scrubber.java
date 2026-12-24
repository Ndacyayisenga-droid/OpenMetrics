package com.openmetrics.operations;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Removes what may identify a person from texts sent to error tracking (docs/ARCHITECTURE.md section 15.2): IPv4
 * and IPv6 addresses and email addresses become {@code [ip]} and {@code [email]}. Error tracking never receives
 * requests, headers or users, so this only guards exception messages that quote input.
 */
final class Scrubber {

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");

    private static final Pattern IPV4 = Pattern.compile("\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b");

    // Candidates for IPv6 addresses, also with an IPv4 address at the end (::ffff:198.51.100.4); isIpv6 decides, so
    // that times (12:30:15) stay.
    private static final Pattern IPV6_CANDIDATE =
            Pattern.compile("(?<![\\w:.])(?:[0-9A-Fa-f]{0,4}:){2,7}(?:\\d{1,3}(?:\\.\\d{1,3}){3}|[0-9A-Fa-f]{0,4})(?![\\w:])");

    private Scrubber() {
    }

    /** An IPv6 address is written with {@code ::} and at least one digit, or as all eight groups. */
    private static boolean isIpv6(final String candidate) {
        return candidate.contains("::") ? candidate.chars().anyMatch(c -> c != ':') : candidate.split(":", -1).length == 8;
    }

    /**
     * Returns the text without addresses.
     *
     * @param text the text, or null
     * @return the scrubbed text, or null for null
     */
    static @Nullable String scrub(final @Nullable String text) {
        if (text == null) {
            return null;
        }
        final String withoutEmails = EMAIL.matcher(text).replaceAll("[email]");
        final String withoutIpv6 = IPV6_CANDIDATE.matcher(withoutEmails)
                .replaceAll(match -> isIpv6(match.group()) ? "[ip]" : Matcher.quoteReplacement(match.group()));
        return IPV4.matcher(withoutIpv6).replaceAll("[ip]");
    }
}

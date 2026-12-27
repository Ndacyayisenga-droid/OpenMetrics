package com.openmetrics.sites.trackingkeys;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A pattern of page paths whose events a site excludes, for example {@code /admin/**} or {@code /preview/*}: it starts
 * with {@code /}; {@code *} stands for any characters within one path segment (no {@code /}), {@code **} for any
 * characters including {@code /}; everything else matches itself, case-sensitively. A trailing {@code /**} also
 * matches the path without it: {@code /admin/**} matches {@code /admin}. A pattern matches the whole path, without
 * query string or fragment.
 *
 * @param text the pattern as written
 */
public record PathPattern(String text) {

    /** The longest pattern. */
    public static final int MAX_LENGTH = 200;

    /**
     * Checks the pattern.
     *
     * @param text the pattern
     * @throws IllegalArgumentException if it does not start with {@code /}, is longer than {@link #MAX_LENGTH}, or
     *         holds whitespace, control characters, {@code ?} or {@code #}, or three asterisks in a row
     */
    public PathPattern {
        Objects.requireNonNull(text, "text must not be null");
        if (!text.startsWith("/")) {
            throw new IllegalArgumentException("A path pattern starts with /");
        }
        if (text.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("A path pattern has at most " + MAX_LENGTH + " characters");
        }
        if (text.codePoints().anyMatch(c -> Character.isWhitespace(c) || Character.isISOControl(c) || c == '?'
                || c == '#')) {
            throw new IllegalArgumentException("A path pattern holds no spaces, control characters, ? or #");
        }
        if (text.contains("***")) {
            throw new IllegalArgumentException("A path pattern holds * or **, never ***");
        }
    }

    /**
     * The pattern as a regular expression that matches whole paths.
     *
     * @return the expression
     */
    Pattern compile() {
        if (text.endsWith("/**") && text.length() > 3) {
            return Pattern.compile(glob(text.substring(0, text.length() - 3)) + "(?:/.*)?", Pattern.DOTALL);
        }
        return Pattern.compile(glob(text), Pattern.DOTALL);
    }

    private static String glob(final String text) {
        final StringBuilder regex = new StringBuilder();
        int literalStart = 0;
        int index = 0;
        while (index < text.length()) {
            if (text.charAt(index) != '*') {
                index++;
                continue;
            }
            if (index > literalStart) {
                regex.append(Pattern.quote(text.substring(literalStart, index)));
            }
            if (index + 1 < text.length() && text.charAt(index + 1) == '*') {
                regex.append(".*");
                index += 2;
            } else {
                regex.append("[^/]*");
                index++;
            }
            literalStart = index;
        }
        if (literalStart < text.length()) {
            regex.append(Pattern.quote(text.substring(literalStart)));
        }
        return regex.toString();
    }
}

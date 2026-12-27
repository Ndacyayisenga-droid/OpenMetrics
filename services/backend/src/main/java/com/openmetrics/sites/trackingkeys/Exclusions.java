package com.openmetrics.sites.trackingkeys;

import com.openmetrics.AddressRange;
import java.net.InetAddress;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * The events a site excludes (docs/ARCHITECTURE.md feature T10): those on paths matching one of its patterns, and
 * those from client addresses in one of its IP ranges. Ingest drops them before storage and only counts them.
 *
 * @param paths the path patterns
 * @param ranges the IP ranges
 */
public record Exclusions(List<PathPattern> paths, List<AddressRange> ranges) {

    /** The most path patterns, and separately the most IP ranges, a site may exclude. */
    public static final int MAX_ENTRIES = 50;

    /** No exclusions. */
    public static final Exclusions NONE = new Exclusions(List.of(), List.of());

    /**
     * Creates exclusions.
     *
     * @param paths the path patterns
     * @param ranges the IP ranges
     */
    public Exclusions {
        paths = List.copyOf(Objects.requireNonNull(paths, "paths must not be null"));
        ranges = List.copyOf(Objects.requireNonNull(ranges, "ranges must not be null"));
    }

    /**
     * Reads exclusions as stored.
     *
     * @param paths the path patterns
     * @param ranges the IP ranges in CIDR notation
     * @return the exclusions
     * @throws IllegalArgumentException if a pattern or range is not valid
     */
    public static Exclusions of(final List<String> paths, final List<String> ranges) {
        return new Exclusions(paths.stream().map(PathPattern::new).toList(),
                ranges.stream().map(AddressRange::parse).toList());
    }

    /**
     * Compiles the path patterns for matching.
     *
     * @return a matcher of these exclusions
     */
    public Matcher matcher() {
        if (paths.isEmpty()) {
            return new Matcher(null, ranges);
        }
        final String any = String.join("|", paths.stream().map(path -> "(?:" + path.compile().pattern() + ")")
                .toList());
        return new Matcher(Pattern.compile(any, Pattern.DOTALL), ranges);
    }

    /**
     * Tells whether an event is excluded. Never keeps the address.
     *
     * @param paths the compiled path patterns, or {@code null} if there are none
     * @param ranges the IP ranges
     */
    public record Matcher(@Nullable Pattern paths, List<AddressRange> ranges) {

        /**
         * Creates a matcher.
         *
         * @param paths the compiled patterns, or {@code null}
         * @param ranges the ranges
         */
        public Matcher {
            ranges = List.copyOf(Objects.requireNonNull(ranges, "ranges must not be null"));
        }

        /**
         * Whether an event on a path from an address is excluded.
         *
         * @param path the page path without query string, or {@code null} if the event has no page
         * @param address the client address, or {@code null} if it is not known
         * @return {@code true} if the path matches a pattern or the address is in a range
         */
        public boolean excludes(final @Nullable String path, final @Nullable InetAddress address) {
            if (path != null && paths != null && paths.matcher(path).matches()) {
                return true;
            }
            if (address != null) {
                for (final AddressRange range : ranges) {
                    if (range.contains(address)) {
                        return true;
                    }
                }
            }
            return false;
        }

        /**
         * Whether nothing is excluded.
         *
         * @return {@code true} if there are no patterns and no ranges
         */
        public boolean isEmpty() {
            return paths == null && ranges.isEmpty();
        }
    }
}

package com.openmetrics.sites.trackingkeys;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetAddress;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The page paths and IP ranges whose events a site excludes. */
class ExclusionsTests {

    private static boolean excludesPath(final String pattern, final String path) {
        return Exclusions.of(List.of(pattern), List.of()).matcher().excludes(path, null);
    }

    private static boolean excludesAddress(final String range, final String address) {
        return Exclusions.of(List.of(), List.of(range)).matcher().excludes("/", InetAddress.ofLiteral(address));
    }

    @Nested
    class Paths {

        @ParameterizedTest
        @CsvSource({
            "/admin, /admin, true",
            "/admin, /admin/, false",
            "/admin, /Admin, false",
            "/admin, /admin/users, false",
            "/admin/*, /admin/users, true",
            "/admin/*, /admin/, true",
            "/admin/*, /admin/users/1, false",
            "/admin/*, /admin, false",
            "/admin/**, /admin/users/1/edit, true",
            "/admin/**, /admin/, true",
            "/admin/**, /admin, true",
            "/shop/*/**, /shop/a, true",
            "/shop/*/**, /shop/a/b/c, true",
            "/shop/*/**, /shop, false",
            "/admin/**, /administrator, false",
            "/admin**, /administrator/x, true",
            "/*/preview, /blog/preview, true",
            "/*/preview, /blog/2026/preview, false",
            "/**/preview, /blog/2026/preview, true",
            "/**, /, true",
            "/shop/*.html, /shop/cart.html, true",
            "/shop/*.html, /shop/cartXhtml, false",
            "/a+b/(x), /a+b/(x), true",
            "/a+b/(x), /aab/x, false",
            "/[ab], /a, false",
        })
        void matchTheWholePath(final String pattern, final String path, final boolean excluded) {
            assertThat(excludesPath(pattern, path)).as("%s matches %s", pattern, path).isEqualTo(excluded);
        }

        @Test
        void matchAnyOfSeveralPatterns() {
            // GIVEN
            final Exclusions.Matcher matcher = Exclusions.of(List.of("/admin/**", "/preview/*"), List.of()).matcher();

            // THEN
            assertThat(matcher.excludes("/admin/x", null)).as("first pattern").isTrue();
            assertThat(matcher.excludes("/preview/x", null)).as("second pattern").isTrue();
            assertThat(matcher.excludes("/blog", null)).as("neither").isFalse();
        }

        @Test
        void neverExcludeAnEventWithoutPath() {
            assertThat(Exclusions.of(List.of("/**"), List.of()).matcher().excludes(null, null))
                    .as("an event without url").isFalse();
        }

        @ParameterizedTest
        @ValueSource(strings = {"", "admin", "*/admin", "/admin page", "/admin?x=1", "/admin#top", "/a***",
            "/tab\there"})
        void refuseInvalidPatterns(final String pattern) {
            assertThatThrownBy(() -> new PathPattern(pattern)).as("pattern %s", pattern)
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        void refuseLongPatterns() {
            // GIVEN
            final String longest = "/" + "a".repeat(PathPattern.MAX_LENGTH - 1);

            // THEN
            assertThat(new PathPattern(longest).text()).as("200 characters").hasSize(200);
            assertThatThrownBy(() -> new PathPattern(longest + "a")).as("201 characters")
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    class Addresses {

        @ParameterizedTest
        @CsvSource({
            "203.0.113.0/24, 203.0.113.77, true",
            "203.0.113.0/24, 203.0.114.1, false",
            "192.0.2.7, 192.0.2.7, true",
            "192.0.2.7, 192.0.2.8, false",
            "2001:db8:1234::/48, 2001:db8:1234:ffff::1, true",
            "2001:db8:1234::/48, 2001:db8:1235::1, false",
            "203.0.113.0/24, 2001:db8::1, false",
        })
        void matchTheRanges(final String range, final String address, final boolean excluded) {
            assertThat(excludesAddress(range, address)).as("%s contains %s", range, address).isEqualTo(excluded);
        }

        @Test
        void neverExcludeAnEventWithoutAddress() {
            assertThat(Exclusions.of(List.of(), List.of("0.0.0.0/0")).matcher().excludes("/", null))
                    .as("an event without address").isFalse();
        }
    }

    @Test
    void excludeNothingWithoutPatternsAndRanges() {
        // GIVEN
        final Exclusions.Matcher matcher = Exclusions.NONE.matcher();

        // THEN
        assertThat(matcher.isEmpty()).as("empty").isTrue();
        assertThat(matcher.excludes("/admin", InetAddress.ofLiteral("10.0.0.1"))).as("excludes").isFalse();
        assertThat(Exclusions.of(List.of("/a"), List.of()).matcher().isEmpty()).as("with a pattern").isFalse();
        assertThat(Exclusions.of(List.of(), List.of("10.0.0.0/8")).matcher().isEmpty()).as("with a range").isFalse();
    }
}

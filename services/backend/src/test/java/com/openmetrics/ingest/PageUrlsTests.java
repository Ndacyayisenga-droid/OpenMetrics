package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * {@link PageUrls}: no query string is stored apart from the five UTM parameters, and no fragment
 * (docs/ARCHITECTURE.md, section 15.1).
 */
class PageUrlsTests {

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
        https://shop.example.com                                          | shop.example.com | /
        https://shop.example.com/                                         | shop.example.com | /
        https://shop.example.com?email=ada@example.com                    | shop.example.com | /
        https://Shop.Example.com:8443/pricing                             | shop.example.com | /pricing
        https://shop.example.com/checkout/done?order=42&token=secret      | shop.example.com | /checkout/done
        https://shop.example.com/search?q=private+words#results           | shop.example.com | /search
        https://shop.example.com/docs#section-2                           | shop.example.com | /docs
        https://shop.example.com/caf%C3%A9/a[b]                           | shop.example.com | /caf%C3%A9/a[b]
        https://user:pw@shop.example.com/a/b/                             | shop.example.com | /a/b/
        """)
    void shouldKeepHostnameAndPathOnly(final String url, final String hostname, final String pathname) {
        // WHEN
        final PageUrls.Page page = PageUrls.page(url);

        // THEN
        assertThat(page.hostname()).as("hostname").isEqualTo(hostname);
        assertThat(page.pathname()).as("pathname").isEqualTo(pathname);
    }

    @Test
    void shouldReadTheFiveUtmParametersAndNothingElse() {
        // WHEN
        final PageUrls.Page page = PageUrls.page("https://shop.example.com/landing?email=ada%40example.com"
                + "&utm_source=newsletter&utm_medium=email&utm_campaign=winter+sale&utm_term=boots"
                + "&utm_content=hero%20banner&gclid=abc&utm_id=7#top");

        // THEN
        assertThat(page.utm()).isEqualTo(new PageUrls.Utm("newsletter", "email", "winter sale", "boots",
                "hero banner"));
        assertThat(page.pathname()).as("pathname").isEqualTo("/landing");
        assertThat(page.toString()).as("everything stored").doesNotContain("ada", "gclid", "abc", "utm_id", "top");
    }

    @Test
    void shouldTakeTheFirstOfRepeatedParametersCaseInsensitively() {
        assertThat(PageUrls.page("https://a.example/?UTM_SOURCE=First&utm_source=second&utm_medium=").utm())
                .isEqualTo(new PageUrls.Utm("First", "", "", "", ""));
    }

    @Test
    void shouldIgnoreUtmParametersInTheFragment() {
        assertThat(PageUrls.page("https://a.example/#?utm_source=x").utm()).isEqualTo(PageUrls.Utm.NONE);
    }

    @Test
    void shouldReadAQueryWhoseValuesContainQuestionMarks() {
        assertThat(PageUrls.page("https://a.example/?utm_source=a?b&utm_medium=c#d?utm_term=e").utm())
                .isEqualTo(new PageUrls.Utm("a?b", "c", "", "", ""));
    }

    @Test
    void shouldKeepMalformedEscapesAndTrimAndCutValues() {
        // WHEN
        final PageUrls.Utm utm = PageUrls.page("https://a.example/?utm_source=%E0%A4%A&utm_campaign=+x+&utm_term="
                + "y".repeat(300)).utm();

        // THEN
        assertThat(utm.source()).as("malformed escape").isEqualTo("%E0%A4%A");
        assertThat(utm.campaign()).as("trimmed").isEqualTo("x");
        assertThat(utm.term()).as("cut").hasSize(PageUrls.MAX_UTM_LENGTH);
    }

    @Test
    void shouldCutLongPathsWithoutSplittingCharacters() {
        // GIVEN: 1,023 characters, then an emoji (two UTF-16 chars) at the limit
        final String url = "https://a.example/" + "x".repeat(1022) + "😀" + "rest";

        // WHEN
        final String pathname = PageUrls.page(url).pathname();

        // THEN
        assertThat(pathname.codePointCount(0, pathname.length())).isEqualTo(PageUrls.MAX_LENGTH);
        assertThat(pathname).endsWith("😀");
    }

    @Test
    void shouldHaveNoPageWithoutUrl() {
        assertThat(PageUrls.page(null)).isEqualTo(PageUrls.Page.NONE);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "null", textBlock = """
        https://www.google.com/                                      | www.google.com   | /
        https://news.ycombinator.com/item?id=1                       | news.ycombinator.com | /item
        HTTPS://L.Facebook.com/l.php?u=https%3A%2F%2Fshop             | l.facebook.com   | /l.php
        android-app://com.google.android.gm                          | com.google.android.gm |
        android-app://com.Google.Android.Googlequicksearchbox/https/www.google.com | com.google.android.googlequicksearchbox |
        about:blank                                                  |                  |
        ios-app://123/x                                              |                  |
        null                                                         |                  |
        """)
    void shouldKeepHostAndPathOfTheReferrer(final String referrer, final String host, final String path) {
        // WHEN
        final PageUrls.Referrer result = PageUrls.referrer(referrer);

        // THEN
        assertThat(result).isEqualTo(new PageUrls.Referrer(host == null ? "" : host, path == null ? "" : path));
    }
}

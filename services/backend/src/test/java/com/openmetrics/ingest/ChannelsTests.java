package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** {@link Channels}: the basic classification, first matching rule wins. */
class ChannelsTests {

    private static final Set<String> SITE = Set.of("shop.example.com", "www.shop.example.com");

    @ParameterizedTest(name = "source={0} medium={1} referrer={2} -> {3}")
    @CsvSource(delimiter = '|', textBlock = """
                   |          |                           | direct
                   |          | shop.example.com          | direct
                   |          | www.shop.example.com      | direct
        google     | cpc      | www.google.com            | paid
        facebook   | paid_social | l.facebook.com         | paid
                   | display  |                           | paid
        newsletter | email    |                           | email
        newsletter |          |                           | email
                   |          | mail.google.com           | email
                   |          | com.google.android.gm     | email
                   | social   |                           | social
        linkedin   |          |                           | social
                   |          | l.facebook.com            | social
                   |          | t.co                      | social
                   |          | old.reddit.com            | social
                   |          | com.instagram.android     | social
                   |          | www.google.com            | organic_search
                   |          | www.google.co.uk          | organic_search
                   |          | google.de                 | organic_search
                   |          | duckduckgo.com            | organic_search
                   |          | search.brave.com          | organic_search
                   |          | com.google.android.googlequicksearchbox | organic_search
                   | organic  |                           | organic_search
                   |          | docs.google.com           | referral
                   |          | news.ycombinator.com      | referral
                   |          | facebook.com.evil.example | referral
        partner    |          |                           | referral
                   |          | example.org               | referral
        """)
    void shouldClassify(final String source, final String medium, final String referrer, final String channel) {
        // GIVEN
        final PageUrls.Utm utm = new PageUrls.Utm(orEmpty(source), orEmpty(medium), "", "", "");

        // THEN
        assertThat(Channels.classify(utm, orEmpty(referrer), SITE)).isEqualTo(channel);
    }

    private static String orEmpty(final String value) {
        return value == null ? "" : value;
    }
}

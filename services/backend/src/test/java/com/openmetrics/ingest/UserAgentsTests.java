package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** {@link UserAgents}: browser, operating system, device type and bots from real user agents. */
class UserAgentsTests {

    /** Shared: the analyzer takes about a second to start. */
    static final UserAgents USER_AGENTS = new UserAgents();

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
        Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 | Chrome | 131 | Windows | | desktop
        Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0 | Edge | 131 | Windows | | desktop
        Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Safari/605.1.15 | Safari | 18 | macOS | | desktop
        Mozilla/5.0 (Macintosh; Intel Mac OS X 10.15; rv:133.0) Gecko/20100101 Firefox/133.0 | Firefox | 133 | macOS | | desktop
        Mozilla/5.0 (X11; Linux x86_64; rv:133.0) Gecko/20100101 Firefox/133.0 | Firefox | 133 | Linux | | desktop
        Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Mobile/15E148 Safari/604.1 | Safari | 18 | iOS | 18 | mobile
        Mozilla/5.0 (iPad; CPU OS 17_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Mobile/15E148 Safari/604.1 | Safari | 17 | iOS | 17 | tablet
        Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36 | Chrome | 131 | Android | | mobile
        Mozilla/5.0 (Linux; Android 14; SM-X710) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 | Chrome | 131 | Android | 14 | tablet
        Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) SamsungBrowser/26.0 Chrome/122.0.0.0 Mobile Safari/537.36 | SamsungBrowser | 26 | Android | | mobile
        """)
    void shouldReadBrowserOperatingSystemAndDevice(final String userAgent, final String browser,
            final String browserVersion, final String os, final String osVersion, final String device) {
        // WHEN
        final UserAgents.Agent agent = USER_AGENTS.parse(userAgent);

        // THEN
        assertThat(agent).isEqualTo(new UserAgents.Agent(browser, browserVersion, os,
                osVersion == null ? "" : osVersion, device, false));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)",
        "Mozilla/5.0 AppleWebKit/537.36 (KHTML, like Gecko; compatible; bingbot/2.0; +http://www.bing.com/bingbot.htm) Chrome/116.0.1938.76 Safari/537.36",
        "Mozilla/5.0 (compatible; GPTBot/1.2; +https://openai.com/gptbot)",
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) HeadlessChrome/131.0.0.0 Safari/537.36",
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 (compatible; PhantomJS)",
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Puppeteer",
        "curl/8.7.1",
        "python-requests/2.32.3",
        "Go-http-client/2.0",
        "Java/25"
    })
    void shouldRecognizeBotsAndAutomation(final String userAgent) {
        // WHEN
        final UserAgents.Agent agent = USER_AGENTS.parse(userAgent);

        // THEN: a bot has no device or operating system in the breakdowns
        assertThat(agent.bot()).as("bot").isTrue();
        assertThat(agent.deviceType()).as("device type").isEmpty();
        assertThat(agent.os()).as("os").isEmpty();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void shouldTreatAMissingUserAgentAsABot(final String userAgent) {
        assertThat(USER_AGENTS.parse(userAgent).bot()).as("bot").isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Mozilla/5.0", "nothing/1.0 (whatever)"})
    void shouldLeaveWhatIsUnknownEmpty(final String userAgent) {
        // WHEN
        final UserAgents.Agent agent = USER_AGENTS.parse(userAgent);

        // THEN: never Yauaa's placeholders
        assertThat(agent.browser() + agent.browserVersion() + agent.os() + agent.osVersion())
                .doesNotContain("Unknown", "??", ">=");
    }

    @ParameterizedTest
    @ValueSource(ints = {1025, 100_000})
    void shouldParseOverlongUserAgents(final int length) {
        // GIVEN
        final String userAgent = "Mozilla/5.0 (X11; Linux x86_64; rv:133.0) Gecko/20100101 Firefox/133.0 "
                + "x".repeat(length);

        // WHEN
        final UserAgents.Agent agent = USER_AGENTS.parse(userAgent);

        // THEN
        assertThat(agent.browser()).as("browser").isNotNull();
    }
}

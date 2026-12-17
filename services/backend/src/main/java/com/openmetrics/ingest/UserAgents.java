package com.openmetrics.ingest;

import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import nl.basjes.parse.useragent.UserAgent;
import nl.basjes.parse.useragent.UserAgentAnalyzer;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Reads the browser, operating system, device type and whether the client is a bot from the {@code User-Agent}
 * header (docs/ARCHITECTURE.md, sections 7.7 and 8.2), with Yauaa. The user agent itself is never stored; it is
 * used in memory only (and, from #51, for the visitor hash).
 *
 * <p>Values follow the breakdowns of contracts/openapi.yaml: the device type is {@code desktop}, {@code mobile} or
 * {@code tablet}, and versions are the major version only. Anything not known is an empty string. A request is a bot
 * when Yauaa classifies the agent or device as a robot, a cloud client (curl, HTTP libraries), a test client or a
 * hacker, when the user agent names a headless browser or automation tool, or when there is no user agent at all
 * (no plausible browser context). Bot events are accepted and stored, marked, and excluded from metrics.
 *
 * <p>The analyzer keeps about 120 MB of rules in memory and takes about a second to start; it is created once, in
 * the roles that run ingest.
 */
@Component
class UserAgents {

    /**
     * What a user agent says about the client.
     *
     * @param browser the browser name, for example {@code Firefox}
     * @param browserVersion the browser's major version, for example {@code 133}
     * @param os the operating system, for example {@code Android} or {@code macOS}
     * @param osVersion the operating system's major version, if the user agent states it
     * @param deviceType {@code desktop}, {@code mobile} or {@code tablet}
     * @param bot whether the client is a bot
     */
    record Agent(String browser, String browserVersion, String os, String osVersion, String deviceType,
            boolean bot) {

        Agent {
            Objects.requireNonNull(browser, "browser must not be null");
            Objects.requireNonNull(browserVersion, "browserVersion must not be null");
            Objects.requireNonNull(os, "os must not be null");
            Objects.requireNonNull(osVersion, "osVersion must not be null");
            Objects.requireNonNull(deviceType, "deviceType must not be null");
        }
    }

    private static final String AGENT_CLASS = UserAgent.AGENT_CLASS;

    private static final String AGENT_NAME = UserAgent.AGENT_NAME;

    private static final String AGENT_VERSION_MAJOR = UserAgent.AGENT_VERSION_MAJOR;

    private static final String OS_NAME = UserAgent.OPERATING_SYSTEM_NAME;

    private static final String OS_VERSION_MAJOR = UserAgent.OPERATING_SYSTEM_VERSION_MAJOR;

    private static final String DEVICE_CLASS = UserAgent.DEVICE_CLASS;

    /** Agent classes of clients that are not people using a browser or an app. */
    private static final Set<String> BOT_AGENT_CLASSES = Set.of("Robot", "Robot Mobile", "Robot Imitator",
            "Cloud Application", "Special", "Testclient", "Hacker");

    private static final Set<String> BOT_DEVICE_CLASSES = Set.of("Robot", "Robot Mobile", "Robot Imitator", "Hacker");

    /** Headless browsers and automation tools Yauaa may report as an ordinary browser. */
    private static final Pattern AUTOMATION = Pattern.compile(
            "headless|phantomjs|puppeteer|playwright|selenium|webdriver|electron/|lighthouse|pagespeed");

    /** The user agents' longest accepted length; longer ones are cut before parsing. */
    private static final int MAX_LENGTH = 1024;

    private final UserAgentAnalyzer analyzer;

    UserAgents() {
        this.analyzer = UserAgentAnalyzer.newBuilder()
                .hideMatcherLoadStats()
                .dropTests()
                .withCache(10_000)
                .withFields(AGENT_CLASS, AGENT_NAME, AGENT_VERSION_MAJOR, OS_NAME, OS_VERSION_MAJOR, DEVICE_CLASS)
                .immediateInitialization()
                .build();
    }

    /**
     * Parses a user agent.
     *
     * @param userAgent the {@code User-Agent} header, or {@code null} if there was none
     * @return what it says about the client
     */
    Agent parse(final @Nullable String userAgent) {
        final String text = userAgent == null ? "" : userAgent.strip();
        final UserAgent parsed = analyzer.parse(text.length() > MAX_LENGTH ? text.substring(0, MAX_LENGTH) : text);
        final boolean bot = text.isEmpty()
                || BOT_AGENT_CLASSES.contains(parsed.getValue(AGENT_CLASS))
                || BOT_DEVICE_CLASSES.contains(parsed.getValue(DEVICE_CLASS))
                || AUTOMATION.matcher(text.toLowerCase(Locale.ROOT)).find();
        if (bot) {
            // A bot's "browser" and "device" would only add noise to the breakdowns.
            return new Agent(known(parsed.getValue(AGENT_NAME)), "", "", "", "", true);
        }
        return new Agent(known(parsed.getValue(AGENT_NAME)), version(parsed.getValue(AGENT_VERSION_MAJOR)),
                os(parsed.getValue(OS_NAME)), version(parsed.getValue(OS_VERSION_MAJOR)),
                deviceType(parsed.getValue(DEVICE_CLASS)), false);
    }

    private static String known(final String value) {
        return value.isBlank() || value.startsWith("Unknown") || value.contains("??") ? "" : value;
    }

    /** A major version as digits only: Yauaa also reports {@code ??} and ranges like {@code >=10.15}. */
    private static String version(final String value) {
        return value.matches("[0-9]{1,6}") ? value : "";
    }

    private static String os(final String value) {
        return switch (value) {
            case "Windows NT" -> "Windows";
            case "Mac OS", "Mac OS X" -> "macOS";
            case "Chrome OS" -> "ChromeOS";
            default -> known(value);
        };
    }

    private static String deviceType(final String deviceClass) {
        return switch (deviceClass) {
            case "Desktop" -> "desktop";
            case "Phone", "Mobile", "Watch", "Handheld Game Console" -> "mobile";
            case "Tablet", "eReader" -> "tablet";
            default -> "";
        };
    }
}

package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * {@link Hostnames}: matching is exact and ignores case, port, user info and a trailing dot (contracts/openapi.yaml,
 * {@code HostnameValue}).
 */
class HostnamesTests {

    private static final Set<String> ALLOWED = Set.of("shop.example.com", "xn--bcher-kva.example", "localhost");

    @ParameterizedTest
    @ValueSource(strings = {
        "https://shop.example.com",
        "https://shop.example.com/",
        "http://shop.example.com:8443/checkout?step=2#top",
        "HTTPS://SHOP.Example.COM/Path",
        "https://shop.example.com./",
        "https://user:secret@shop.example.com/",
        "https://evil.net@other@shop.example.com/",
        "https://shop.example.com?query",
        "https://shop.example.com#fragment",
        "https://shop.example.com\\path",
        "https://shop.example.com/a|b/ä",
        "https://bücher.example/",
        "https://xn--bcher-kva.example/",
        "http://localhost:3000"
    })
    void shouldAllowTheHostnamesOfTheSite(final String url) {
        assertThat(Hostnames.isAllowed(url, ALLOWED)).as(url).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "https://www.shop.example.com/",
        "https://example.com/",
        "https://shop.example.com.evil.net/",
        "https://evil.net/?https://shop.example.com",
        "https://evil.net/#@shop.example.com",
        "https://shop.example.com@evil.net/",
        "https://[::1]:8080/",
        "https://127.0.0.1/",
        "https:///path",
        "https://",
        "shop.example.com",
        "null",
        "",
        "https://bad..name/"
    })
    void shouldRefuseOtherHostnames(final String url) {
        assertThat(Hostnames.isAllowed(url, ALLOWED)).as(url).isFalse();
    }
}

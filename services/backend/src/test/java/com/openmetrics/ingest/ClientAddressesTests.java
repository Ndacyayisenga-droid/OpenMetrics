package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * {@link ClientAddresses}: {@code X-Forwarded-For} is read only from trusted proxies, from the right, so a client
 * cannot choose the address it is limited by (docs/ARCHITECTURE.md, section 15.2).
 */
class ClientAddressesTests {

    private static MockHttpServletRequest request(final String remote, final String... forwardedFor) {
        final MockHttpServletRequest request = new MockHttpServletRequest("POST", "/t/v1/events");
        request.setRemoteAddr(remote);
        for (final String header : forwardedFor) {
            request.addHeader("X-Forwarded-For", header);
        }
        return request;
    }

    private static String client(final ClientAddresses addresses, final String remote, final String... forwardedFor) {
        return addresses.of(request(remote, forwardedFor)).getHostAddress();
    }

    @Nested
    class WithoutTrustedProxies {

        private final ClientAddresses addresses = new ClientAddresses(TestIngestProperties.of());

        @Test
        void shouldUseTheConnectionAddress() {
            assertThat(client(addresses, "203.0.113.9")).isEqualTo("203.0.113.9");
        }

        @Test
        void shouldIgnoreXForwardedFor() {
            // GIVEN: a client that claims another address
            assertThat(client(addresses, "203.0.113.9", "198.51.100.1")).isEqualTo("203.0.113.9");
        }

        @Test
        void shouldIgnoreXForwardedForFromAPrivateAddressToo() {
            assertThat(client(addresses, "10.0.3.2", "198.51.100.1")).isEqualTo("10.0.3.2");
        }
    }

    @Nested
    class BehindTrustedProxies {

        /** The reverse proxy at 10.0.3.2 and a load balancer at 192.0.2.10. */
        private final ClientAddresses addresses = new ClientAddresses(
                TestIngestProperties.of("trusted-proxies", "10.0.0.0/8,192.0.2.10,fc00::/7"));

        @Test
        void shouldTakeTheAddressTheProxyAppended() {
            assertThat(client(addresses, "10.0.3.2", "203.0.113.9")).isEqualTo("203.0.113.9");
        }

        @Test
        void shouldIgnoreAddressesTheClientWroteItself() {
            // GIVEN: the client sent "X-Forwarded-For: 198.51.100.1, 10.0.0.5"; the proxy appended 203.0.113.9
            assertThat(client(addresses, "10.0.3.2", "198.51.100.1, 10.0.0.5, 203.0.113.9"))
                    .isEqualTo("203.0.113.9");
        }

        @Test
        void shouldSkipEveryTrustedProxyFromTheRight() {
            assertThat(client(addresses, "10.0.3.2", "203.0.113.9, 192.0.2.10, 10.0.1.6")).isEqualTo("203.0.113.9");
        }

        @Test
        void shouldReadSeveralHeadersInOrder() {
            assertThat(client(addresses, "10.0.3.2", "198.51.100.1", "203.0.113.9, 10.0.1.6"))
                    .isEqualTo("203.0.113.9");
        }

        @Test
        void shouldUseTheConnectionAddressWithoutHeader() {
            assertThat(client(addresses, "10.0.3.2")).isEqualTo("10.0.3.2");
        }

        @Test
        void shouldUseTheLeftMostAddressWhenEveryHopIsTrusted() {
            assertThat(client(addresses, "10.0.3.2", "10.9.9.9, 10.0.1.6")).isEqualTo("10.9.9.9");
        }

        @Test
        void shouldNotTrustXForwardedForFromAnUntrustedConnection() {
            // GIVEN: a client connects directly and claims to be a proxy's client
            assertThat(client(addresses, "203.0.113.9", "198.51.100.1")).isEqualTo("203.0.113.9");
        }

        @ParameterizedTest
        @ValueSource(strings = {"unknown", "_hidden", "proxy.example.com", "198.51.100.1:99999", "[2001:db8::1",
            "fe80::1%eth0", "127.1", "0x7f.0.0.1", "203.0.113.9:", ""})
        void shouldStopAtAnEntryThatIsNoAddress(final String entry) {
            // WHEN: the proxy at 10.0.1.6 forwarded something that is no address
            final String client = client(addresses, "10.0.3.2", "198.51.100.1, " + entry + ", 10.0.1.6");

            // THEN: the last trusted hop is the client, never an address left of the entry
            assertThat(client).as(entry).isEqualTo(entry.isEmpty() ? "198.51.100.1" : "10.0.1.6");
        }

        @ParameterizedTest
        @CsvSource({
            "203.0.113.9:4711, 203.0.113.9",
            "[2001:db8::1]:4711, 2001:db8:0:0:0:0:0:1",
            "[2001:db8::1], 2001:db8:0:0:0:0:0:1",
            "2001:db8::1, 2001:db8:0:0:0:0:0:1",
            "' 203.0.113.9 ', 203.0.113.9"
        })
        void shouldReadAddressesWithPortsAndBrackets(final String entry, final String expected) {
            assertThat(client(addresses, "10.0.3.2", entry)).as(entry).isEqualTo(expected);
        }

        @Test
        void shouldTrustAnIpv6Proxy() {
            assertThat(client(addresses, "fd12::2", "2001:db8::1")).isEqualTo("2001:db8:0:0:0:0:0:1");
        }
    }

    /** {@link ClientAddresses#forwarded}: the visitor a first-party proxy names in {@code X-OM-Client-IP}. */
    @Nested
    class ForwardedByAFirstPartyProxy {

        /** Ingest's reverse proxy at 10.0.3.2, which sets X-Forwarded-For to the site's proxy, 198.51.100.7. */
        private final ClientAddresses addresses = new ClientAddresses(
                TestIngestProperties.of("trusted-proxies", "10.0.0.0/8"));

        private String forwarded(final @Nullable String clientIp, final String remote, final String... forwardedFor) {
            final MockHttpServletRequest request = request(remote, forwardedFor);
            if (clientIp != null) {
                request.addHeader("X-OM-Client-IP", clientIp);
            }
            return addresses.forwarded(request).getHostAddress();
        }

        @ParameterizedTest
        @CsvSource({
            "203.0.113.9, 203.0.113.9",
            "' 203.0.113.9 ', 203.0.113.9",
            "2001:db8::1, 2001:db8:0:0:0:0:0:1",
            "[2001:db8::1]:4711, 2001:db8:0:0:0:0:0:1"
        })
        void shouldTakeTheVisitorTheProxyNamed(final String clientIp, final String expected) {
            assertThat(forwarded(clientIp, "10.0.3.2", "198.51.100.7")).as(clientIp).isEqualTo(expected);
        }

        @Test
        void shouldTakeTheVisitorFromAProxyThatConnectsDirectly() {
            assertThat(forwarded("203.0.113.9", "198.51.100.7")).isEqualTo("203.0.113.9");
        }

        @ParameterizedTest
        @ValueSource(strings = {"", "unknown", "proxy.example.com", "203.0.113.9, 192.0.2.1"})
        void shouldUseTheProxyWhenItNamesNoAddress(final String clientIp) {
            assertThat(forwarded(clientIp, "10.0.3.2", "198.51.100.7")).as(clientIp).isEqualTo("198.51.100.7");
        }

        @Test
        void shouldUseTheProxyWithoutTheHeader() {
            assertThat(forwarded(null, "10.0.3.2", "198.51.100.7")).isEqualTo("198.51.100.7");
        }

        @Test
        void shouldNotReadTheHeaderForTheClientAddress() {
            // GIVEN: a browser cannot choose its address with the header
            final MockHttpServletRequest request = request("10.0.3.2", "198.51.100.7");
            request.addHeader("X-OM-Client-IP", "203.0.113.9");

            // WHEN / THEN
            assertThat(addresses.of(request).getHostAddress()).isEqualTo("198.51.100.7");
        }
    }
}

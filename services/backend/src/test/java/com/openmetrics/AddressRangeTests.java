package com.openmetrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetAddress;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** {@link AddressRange}: CIDR ranges of IPv4 and IPv6 addresses, parsed without name lookups. */
class AddressRangeTests {

    @ParameterizedTest
    @CsvSource({
        "10.0.0.0/8, 10.0.0.1, true",
        "10.0.0.0/8, 10.255.255.255, true",
        "10.0.0.0/8, 11.0.0.0, false",
        "10.0.3.0/24, 10.0.3.2, true",
        "10.0.3.0/24, 10.0.4.2, false",
        "172.16.0.0/12, 172.31.255.1, true",
        "172.16.0.0/12, 172.32.0.1, false",
        "10.0.3.7/24, 10.0.3.200, true",
        "192.168.1.5, 192.168.1.5, true",
        "192.168.1.5, 192.168.1.6, false",
        "0.0.0.0/0, 203.0.113.9, true",
        "0.0.0.0/0, 2001:db8::1, false",
        "fc00::/7, fd12:3456::1, true",
        "fc00::/7, fe80::1, false",
        "2001:db8::/32, 2001:db8:ffff::1, true",
        "2001:db8::/32, 10.0.0.1, false",
        "::1, ::1, true",
        "10.0.0.0/8, ::ffff:10.1.2.3, true"
    })
    void shouldTellWhetherAnAddressIsInTheRange(final String range, final String address, final boolean contained) {
        assertThat(AddressRange.parse(range).contains(InetAddress.ofLiteral(address))).as("%s in %s", address, range)
                .isEqualTo(contained);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "proxy.example.com", "localhost", "10.0.0.0/33", "10.0.0.0/-1", "10.0.0.0/x",
        "fc00::/129", "10.0.0/8", "127.1", "010.0.0.0/8", "10.0.0.256", "fe80::1%eth0/64", "10.0.0.0/", "/8"})
    void shouldRefuseWhatIsNoAddressRange(final String range) {
        assertThatThrownBy(() -> AddressRange.parse(range)).as(range).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource({
        "10.1.2.3/8, 10.0.0.0/8",
        "192.0.2.7, 192.0.2.7/32",
        "0.0.0.0/0, 0.0.0.0/0",
        "2001:DB8::/32, 2001:db8::/32",
        "2001:db8:0:0:1:0:0:1, 2001:db8::1:0:0:1/128",
        "2001:0:0:1:0:0:0:1, 2001:0:0:1::1/128",
        "fe80::1:2/64, fe80::/64",
        "::1, ::1/128",
        "::, ::/128",
        "1:2:3:4:5:6:7:8, 1:2:3:4:5:6:7:8/128",
        "1:0:3:4:5:6:7:8, 1:0:3:4:5:6:7:8/128",
    })
    void shouldWriteTheCanonicalNotation(final String range, final String canonical) {
        assertThat(AddressRange.parse(range).cidr()).as("canonical notation of %s", range).isEqualTo(canonical);
    }
}

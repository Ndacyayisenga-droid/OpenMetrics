package com.openmetrics.operations;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ScrubberTests {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "Connection from 203.0.113.7 refused|Connection from [ip] refused",
        "client 2001:db8:85a3:0:0:8a2e:370:7334 blocked|client [ip] blocked",
        "client 2001:db8::1 blocked|client [ip] blocked",
        "loopback ::1|loopback [ip]",
        "mapped ::ffff:198.51.100.4|mapped [ip]",
        "user ada.lovelace+test@example.co.uk not found|user [email] not found",
        "at 12:30:15 took PT0.5S|at 12:30:15 took PT0.5S",
        "site 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01 deleted|site 0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01 deleted",
        "version 1.18.1 and Foo::bar|version 1.18.1 and Foo::bar",
    })
    void shouldRemoveAddressesAndKeepTheRest(final String text, final String expected) {
        assertThat(Scrubber.scrub(text)).isEqualTo(expected);
    }
}

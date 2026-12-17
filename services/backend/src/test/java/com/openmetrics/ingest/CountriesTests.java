package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** {@link Countries} against MaxMind's country test database (src/test/resources/geoip). */
class CountriesTests {

    /** The test database, as a file. */
    static final String DATABASE = Path.of("src/test/resources/geoip/GeoIP2-Country-Test.mmdb").toAbsolutePath()
            .toString();

    private static final Countries COUNTRIES = new Countries(DATABASE);

    @AfterAll
    static void close() throws Exception {
        COUNTRIES.close();
    }

    @ParameterizedTest
    @CsvSource({
        "81.2.69.142, GB",
        "89.160.20.112, SE",
        "216.160.83.56, US",
        "175.16.199.1, CN",
        "2001:218::1, JP",
        "::ffff:81.2.69.142, GB",
        // Listed without a country.
        "214.1.1.1, ''",
        // Not in the database.
        "203.0.113.9, ''",
        "10.0.0.1, ''",
        "127.0.0.1, ''",
        "::1, ''"
    })
    void shouldLookUpTheCountry(final String address, final String country) {
        assertThat(COUNTRIES.of(InetAddress.ofLiteral(address))).as(address).isEqualTo(country);
    }

    @Test
    void shouldLeaveEveryCountryUnknownWithoutDatabase() throws Exception {
        try (Countries none = new Countries("")) {
            assertThat(none.of(InetAddress.ofLiteral("81.2.69.142"))).isEmpty();
        }
    }

    @Test
    void shouldRefuseToStartWithADatabaseThatCannotBeRead() {
        assertThatThrownBy(() -> new Countries("/nonexistent/dbip-country-lite.mmdb"))
                .isInstanceOf(UncheckedIOException.class);
        assertThatThrownBy(() -> new Countries(Path.of("pom.xml").toAbsolutePath().toString()))
                .as("not an MMDB file").isInstanceOf(UncheckedIOException.class);
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", textBlock = """
        DE   | DE
        EU   | ''
        AP   | ''
        ZZ   | ''
        XX   | ''
        de   | ''
        DEU  | ''
        D    | ''
        null | ''
        """, delimiter = '|')
    void shouldStoreOnlyCountryCodes(final String code, final String stored) {
        assertThat(Countries.isoCode(code)).isEqualTo(stored);
    }

    @Test
    void shouldNotStoreCodesThatAreNotText() {
        assertThat(Countries.isoCode(276)).isEmpty();
    }
}

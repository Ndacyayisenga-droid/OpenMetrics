package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openmetrics.sites.trackingkeys.LocationPrecision;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * {@link Locations} against MaxMind's country test database and the city test database that {@link TestCityDatabase}
 * writes (src/test/resources/geoip).
 */
class LocationsTests {

    /** The country test database, as a file. */
    static final String DATABASE = Path.of("src/test/resources/geoip/GeoIP2-Country-Test.mmdb").toAbsolutePath()
            .toString();

    /** The city test database, as a file. */
    static final String CITY_DATABASE = TestCityDatabase.FILE.toAbsolutePath().toString();

    private static final Locations COUNTRIES = new Locations(DATABASE);

    private static final Locations CITIES = new Locations(CITY_DATABASE);

    @AfterAll
    static void close() throws Exception {
        COUNTRIES.close();
        CITIES.close();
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
    void shouldLookUpOnlyTheCountryInACountryDatabase(final String address, final String country) {
        assertThat(COUNTRIES.of(InetAddress.ofLiteral(address))).as(address)
                .isEqualTo(new Locations.Location(country, "", ""));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
        81.2.69.142        | GB | England             | London
        ::ffff:81.2.69.142 | GB | England             | London
        89.160.20.112      | SE | Östergötland County | Linköping
        216.160.83.56      | US | Washington          | Milton
        175.16.199.1       | CN | ''                  | ''
        2001:218::1        | JP | Tokyo               | ''
        214.1.1.1          | '' | ''                  | ''
        203.0.113.9        | '' | ''                  | ''
        10.0.0.1           | '' | ''                  | ''
        ::1                | '' | ''                  | ''
        """)
    void shouldLookUpRegionAndCityInACityDatabase(final String address, final String country, final String region,
            final String city) {
        assertThat(CITIES.of(InetAddress.ofLiteral(address))).as(address)
                .isEqualTo(new Locations.Location(country, region, city));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
        CITY    | GB | England | London
        REGION  | GB | England | ''
        COUNTRY | GB | ''      | ''
        """)
    void shouldKeepOnlyWhatTheSiteLocationPrecisionStores(final LocationPrecision precision, final String country,
            final String region, final String city) {
        assertThat(CITIES.of(InetAddress.ofLiteral("81.2.69.142")).at(precision)).as(precision.apiName())
                .isEqualTo(new Locations.Location(country, region, city));
    }

    @Test
    void shouldLeaveEveryLocationUnknownWithoutDatabase() throws Exception {
        try (Locations none = new Locations("")) {
            assertThat(none.of(InetAddress.ofLiteral("81.2.69.142"))).isEqualTo(Locations.Location.UNKNOWN);
        }
    }

    @Test
    void shouldRefuseToStartWithADatabaseThatCannotBeRead() {
        assertThatThrownBy(() -> new Locations("/nonexistent/dbip-city-lite.mmdb"))
                .isInstanceOf(UncheckedIOException.class);
        assertThatThrownBy(() -> new Locations(Path.of("pom.xml").toAbsolutePath().toString()))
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
        assertThat(Locations.isoCode(code)).isEqualTo(stored);
    }

    @Test
    void shouldNotStoreCodesThatAreNotText() {
        assertThat(Locations.isoCode(276)).isEmpty();
    }

    @Test
    void shouldStoreTheEnglishNameTrimmedAndCut() {
        assertThat(Locations.name(Map.of("names", Map.of("en", "  Munich ", "de", "München")))).isEqualTo("Munich");
        assertThat(Locations.name(Map.of("names", Map.of("en", "x".repeat(150)))))
                .hasSize(Locations.MAX_NAME_LENGTH);
        assertThat(Locations.name(Map.of("names", Map.of("de", "München")))).as("no English name").isEmpty();
        assertThat(Locations.name(Map.of("names", Map.of("en", 7)))).as("not text").isEmpty();
        assertThat(Locations.name(Map.of("names", List.of("Munich")))).as("names not a map").isEmpty();
        assertThat(Locations.name("Munich")).as("not a record").isEmpty();
        assertThat(Locations.name(null)).isEmpty();
    }
}

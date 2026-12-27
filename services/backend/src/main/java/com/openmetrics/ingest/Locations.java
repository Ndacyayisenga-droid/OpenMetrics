package com.openmetrics.ingest;

import com.maxmind.db.CHMCache;
import com.maxmind.db.Reader;
import com.openmetrics.sites.trackingkeys.LocationPrecision;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Looks up where a client address is in a GeoIP database in MMDB format (docs/ARCHITECTURE.md, sections 5.4 and
 * 15.1): the country ({@code country.iso_code}), and with a city database also the region (the first of
 * {@code subdivisions}) and the city, by their English names ({@code names.en}). DB-IP IP to Country Lite, which the
 * Docker image contains, gives the country only; DB-IP IP to City Lite and MaxMind GeoLite2 Country or City have the
 * same layout. The address is used in memory only. A location from an address is approximate (docs/privacy.md).
 *
 * <p>The database is {@link IngestProperties#geoipDatabase()}. Without one, every location is unknown (empty
 * strings), which is logged once at startup; a database that is configured but cannot be read stops the startup.
 *
 * <p>The DB-IP data is licensed under CC BY 4.0: pages that show locations link to DB-IP.
 */
@Component
class Locations implements AutoCloseable {

    /**
     * Where an address is; text that is not known is an empty string.
     *
     * @param countryCode the ISO 3166-1 alpha-2 code, for example {@code DE}
     * @param region the English name of the region (state, province), for example {@code Bavaria}
     * @param city the English name of the city, for example {@code Munich}
     */
    record Location(String countryCode, String region, String city) {

        /** Nothing known. */
        static final Location UNKNOWN = new Location("", "", "");

        Location {
            Objects.requireNonNull(countryCode, "countryCode must not be null");
            Objects.requireNonNull(region, "region must not be null");
            Objects.requireNonNull(city, "city must not be null");
        }

        /**
         * The location as precisely as a site stores it (feature P8): the finer fields are empty.
         *
         * @param precision the site's location precision
         * @return this location, without the region and city or the city the precision leaves out
         */
        Location at(final LocationPrecision precision) {
            return new Location(countryCode, precision.keepsRegion() ? region : "", precision.keepsCity() ? city : "");
        }
    }

    private static final Logger LOG = LoggerFactory.getLogger(Locations.class);

    /** The longest region or city name stored; longer names are cut. */
    static final int MAX_NAME_LENGTH = 100;

    /** Codes some databases use for "not a country" (Europe, Asia/Pacific, unknown). */
    private static final Set<String> NOT_COUNTRIES = Set.of("EU", "AP", "ZZ", "XX");

    private final @Nullable Reader reader;

    @Autowired
    Locations(final IngestProperties properties) {
        this(Objects.requireNonNull(properties, "properties must not be null").geoipDatabase());
    }

    /**
     * Opens a database.
     *
     * @param database the path of the MMDB file, or an empty string for none
     * @throws UncheckedIOException if a database is named but cannot be read
     */
    Locations(final String database) {
        Objects.requireNonNull(database, "database must not be null");
        if (database.isBlank()) {
            LOG.warn("No GeoIP database is configured (openmetrics.ingest.geoip-database): every location is unknown");
            this.reader = null;
            return;
        }
        final Path path = Path.of(database);
        try {
            // Memory-mapped: the file is not copied onto the heap.
            this.reader = new Reader(path.toFile(), new CHMCache());
        } catch (final IOException exception) {
            throw new UncheckedIOException("The GeoIP database " + path + " cannot be read", exception);
        }
        LOG.info("GeoIP database {} ({}, built {})", path, reader.getMetadata().databaseType(),
                reader.getMetadata().buildTime());
    }

    /**
     * Returns where an address is.
     *
     * @param address the client address
     * @return the location; its parts are empty where they are not known (private addresses, addresses the database
     *     does not list, a country database for region and city, no database). Without a country, region and city
     *     are left empty too, as they could not be told apart from places of the same name elsewhere.
     */
    Location of(final InetAddress address) {
        Objects.requireNonNull(address, "address must not be null");
        if (reader == null) {
            return Location.UNKNOWN;
        }
        try {
            final @Nullable Map<?, ?> record = reader.get(address, Map.class);
            if (record == null) {
                return Location.UNKNOWN;
            }
            final String country = isoCode(record.get("country") instanceof Map<?, ?> map ? map.get("iso_code") : null);
            if (country.isEmpty()) {
                return Location.UNKNOWN;
            }
            final @Nullable Object subdivisions = record.get("subdivisions");
            final String region = name(subdivisions instanceof List<?> list && !list.isEmpty() ? list.get(0) : null);
            return new Location(country, region, name(record.get("city")));
        } catch (final IOException | RuntimeException exception) {
            // A broken record must not refuse the event: its location is unknown. Only the type is logged, so that no
            // address can reach the log through a message.
            LOG.debug("GeoIP lookup failed: {}", exception.getClass().getName());
            return Location.UNKNOWN;
        }
    }

    /** The English name of a record part ({@code names.en}), trimmed and cut to {@value #MAX_NAME_LENGTH}. */
    static String name(final @Nullable Object part) {
        final @Nullable Object names = part instanceof Map<?, ?> map ? map.get("names") : null;
        final @Nullable Object english = names instanceof Map<?, ?> map ? map.get("en") : null;
        if (!(english instanceof String text)) {
            return "";
        }
        final String trimmed = text.strip();
        return trimmed.length() > MAX_NAME_LENGTH ? trimmed.substring(0, MAX_NAME_LENGTH) : trimmed;
    }

    /**
     * The code as stored: two uppercase letters, and not one of the codes that databases use for regions rather
     * than countries ({@code EU}, {@code AP}, {@code ZZ}, {@code XX}).
     *
     * @param code the {@code iso_code} of a database record, or {@code null}
     * @return the code, or an empty string
     */
    static String isoCode(final @Nullable Object code) {
        return code instanceof String iso && iso.matches("[A-Z]{2}") && !NOT_COUNTRIES.contains(iso) ? iso : "";
    }

    @Override
    public void close() throws IOException {
        if (reader != null) {
            reader.close();
        }
    }
}

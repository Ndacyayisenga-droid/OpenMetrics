package com.openmetrics.ingest;

import com.maxmind.db.CHMCache;
import com.maxmind.db.Reader;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Looks up the country of a client address in a GeoIP database in MMDB format (docs/ARCHITECTURE.md, sections 5.4
 * and 15.1): DB-IP IP to Country Lite, which the Docker image contains, or any database with a
 * {@code country.iso_code} (MaxMind GeoLite2 Country has the same layout). Only the country is read; region and city
 * are not looked up in Phase 1. The address is used in memory only.
 *
 * <p>The database is {@link IngestProperties#geoipDatabase()}. Without one, every country is unknown (an empty
 * string), which is logged once at startup; a database that is configured but cannot be read stops the startup.
 *
 * <p>The DB-IP data is licensed under CC BY 4.0: pages that show countries link to DB-IP.
 */
@Component
class Countries implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(Countries.class);

    /** Codes some databases use for "not a country" (Europe, Asia/Pacific, unknown). */
    private static final Set<String> NOT_COUNTRIES = Set.of("EU", "AP", "ZZ", "XX");

    private final @Nullable Reader reader;

    @Autowired
    Countries(final IngestProperties properties) {
        this(Objects.requireNonNull(properties, "properties must not be null").geoipDatabase());
    }

    /**
     * Opens a database.
     *
     * @param database the path of the MMDB file, or an empty string for none
     * @throws UncheckedIOException if a database is named but cannot be read
     */
    Countries(final String database) {
        Objects.requireNonNull(database, "database must not be null");
        if (database.isBlank()) {
            LOG.warn("No GeoIP database is configured (openmetrics.ingest.geoip-database): every country is unknown");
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
     * Returns the country of an address.
     *
     * @param address the client address
     * @return the ISO 3166-1 alpha-2 code, for example {@code DE}, or an empty string if it is not known (private
     *     addresses, addresses the database does not list, no database)
     */
    String of(final InetAddress address) {
        Objects.requireNonNull(address, "address must not be null");
        if (reader == null) {
            return "";
        }
        try {
            final @Nullable Map<?, ?> record = reader.get(address, Map.class);
            final @Nullable Object country = record == null ? null : record.get("country");
            return isoCode(country instanceof Map<?, ?> map ? map.get("iso_code") : null);
        } catch (final IOException | RuntimeException exception) {
            // A broken record must not refuse the event: its country is unknown. Only the type is logged, so that no
            // address can reach the log through a message.
            LOG.debug("GeoIP lookup failed: {}", exception.getClass().getName());
            return "";
        }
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

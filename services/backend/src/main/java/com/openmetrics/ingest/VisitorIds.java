package com.openmetrics.ingest;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.openmetrics.privacy.salts.DailySalts;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * The visitor hash (docs/ARCHITECTURE.md section 6.1, ADR 008):
 * {@code visitor_id = HMAC-SHA256(salt[site, local_date], ip ‖ user_agent)}, the first 64 bits. The same client on
 * the same local date of a site gets the same id; on the next date, or on another site, a different one. The IP
 * address and the user agent are used here and nowhere after: only the hash leaves this class.
 *
 * <p>The address is hashed as 16 bytes (IPv4 as an IPv4-mapped IPv6 address), so the input has a fixed-length
 * prefix and an address cannot run into the user agent. The salts come from the privacy module ({@link DailySalts})
 * and are kept in memory until they were not used for {@value #SALT_IDLE_HOURS} hour, so a salt leaves memory soon
 * after its date has passed.
 */
@Component
class VisitorIds {

    /** Where the salts come from. */
    @FunctionalInterface
    interface Salts {

        /**
         * The salt of a site for a local date.
         *
         * @param siteId the site
         * @param localDate the site-local date
         * @return the salt
         */
        byte[] salt(UUID siteId, LocalDate localDate);
    }

    static final int SALT_IDLE_HOURS = 1;

    private static final String HMAC = "HmacSHA256";

    private static final int CACHED_SALTS = 10_000;

    private record Day(UUID siteId, LocalDate localDate) {
    }

    private final Salts salts;

    private final Cache<Day, SecretKeySpec> keys;

    @Autowired
    VisitorIds(final DailySalts dailySalts) {
        this(Objects.requireNonNull(dailySalts, "dailySalts must not be null")::salt);
    }

    VisitorIds(final Salts salts) {
        this.salts = Objects.requireNonNull(salts, "salts must not be null");
        this.keys = Caffeine.newBuilder()
                .expireAfterAccess(Duration.ofHours(SALT_IDLE_HOURS))
                .maximumSize(CACHED_SALTS)
                .build();
    }

    /**
     * Hashes a visitor.
     *
     * @param siteId the site
     * @param localDate the site-local date of the event
     * @param client the client address
     * @param userAgent the {@code User-Agent} header, or {@code null} (hashed as empty)
     * @return the visitor id: the first 64 bits of the HMAC, big-endian; ClickHouse stores it as {@code UInt64}
     * @throws org.springframework.dao.DataAccessException if the salt cannot be read or created
     */
    long of(final UUID siteId, final LocalDate localDate, final InetAddress client, final @Nullable String userAgent) {
        Objects.requireNonNull(siteId, "siteId must not be null");
        Objects.requireNonNull(localDate, "localDate must not be null");
        Objects.requireNonNull(client, "client must not be null");
        final SecretKeySpec key = keys.get(new Day(siteId, localDate),
                day -> new SecretKeySpec(salts.salt(day.siteId(), day.localDate()), HMAC));
        try {
            final Mac mac = Mac.getInstance(HMAC);
            mac.init(key);
            mac.update(address(client));
            mac.update((userAgent == null ? "" : userAgent).getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.wrap(mac.doFinal()).getLong();
        } catch (final GeneralSecurityException exception) {
            throw new IllegalStateException("HMAC-SHA256 is not available", exception);
        }
    }

    /** The address as 16 bytes; IPv4 as {@code ::ffff:a.b.c.d}. */
    private static byte[] address(final InetAddress client) {
        final byte[] bytes = client.getAddress();
        if (!(client instanceof Inet4Address)) {
            return bytes;
        }
        final byte[] mapped = new byte[16];
        mapped[10] = (byte) 0xff;
        mapped[11] = (byte) 0xff;
        System.arraycopy(bytes, 0, mapped, 12, 4);
        return mapped;
    }
}

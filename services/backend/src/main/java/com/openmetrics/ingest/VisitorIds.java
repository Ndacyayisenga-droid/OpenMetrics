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
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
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
 *
 * <p><b>Midnight carry-over</b> (section 6.3, {@link #of(UUID, ZoneId, Instant, InetAddress, String)}): the salt
 * changes at local midnight, which would split the visit of someone active across it. So the ids of visitors active in
 * the last {@value #CARRY_OVER_MINUTES} minutes of a local day are remembered with the time of their last event, and
 * during the first {@value #CARRY_OVER_MINUTES} minutes of the next day an event is also hashed with the previous
 * day's salt: if that id was active within the last {@value #CARRY_OVER_MINUTES} minutes, the event keeps it. A
 * visitor who was carried over keeps the previous day's id for as long as the visit goes on (no gap over
 * {@value #CARRY_OVER_MINUTES} minutes), also after the window, through a map from the new day's id to the old one;
 * so after the window the previous day's salt is not needed any more and the privacy module deletes it.
 *
 * <p>Both maps are in memory only and per instance: after a restart close to midnight, or when another instance
 * handles a visitor's next request, that visit splits at midnight as it did without carry-over. Each map holds at
 * most {@value #MAX_REMEMBERED} visitors; under more traffic the oldest are dropped, with the same effect.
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

    /** The length of the carry-over window after local midnight, and the longest gap within a visit. */
    static final int CARRY_OVER_MINUTES = 30;

    static final int MAX_REMEMBERED = 200_000;

    private static final Duration CARRY_OVER = Duration.ofMinutes(CARRY_OVER_MINUTES);

    private static final String HMAC = "HmacSHA256";

    private static final int CACHED_SALTS = 10_000;

    private record Day(UUID siteId, LocalDate localDate) {
    }

    private record Visitor(UUID siteId, long visitorId) {
    }

    /** A carried-over visitor: the previous day's id it keeps, and the time of its last event. */
    private record CarriedOver(long visitorId, Instant lastSeen) {
    }

    private final Salts salts;

    private final Cache<Day, SecretKeySpec> keys;

    /** Visitors active in the last minutes of a local day, with the time of their last event. */
    private final Cache<Visitor, Instant> activeBeforeMidnight;

    /** Sites with an entry in {@link #activeBeforeMidnight}: others skip the second hash. */
    private final Cache<UUID, Boolean> sitesActiveBeforeMidnight;

    /** Carried-over visitors, by their id of the new day. */
    private final Cache<Visitor, CarriedOver> carriedOver;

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
        // Kept a little longer than the window: whether an entry still counts is decided by the event times.
        final Duration remembered = CARRY_OVER.plusMinutes(5);
        this.activeBeforeMidnight = Caffeine.newBuilder().expireAfterWrite(remembered).maximumSize(MAX_REMEMBERED)
                .build();
        this.sitesActiveBeforeMidnight = Caffeine.newBuilder().expireAfterWrite(remembered).build();
        this.carriedOver = Caffeine.newBuilder().expireAfterWrite(remembered).maximumSize(MAX_REMEMBERED).build();
    }

    /**
     * The visitor id of an event, with the midnight carry-over (see the class description): the hash of the event's
     * local date, or the previous day's id if the visitor was active just before midnight and the visit goes on.
     *
     * @param siteId the site
     * @param zone the site's timezone
     * @param receivedAt when the event was received; its date in {@code zone} is the event's local date
     * @param client the client address
     * @param userAgent the {@code User-Agent} header, or {@code null} (hashed as empty)
     * @return the visitor id
     * @throws org.springframework.dao.DataAccessException if a salt cannot be read or created
     */
    long of(final UUID siteId, final ZoneId zone, final Instant receivedAt, final InetAddress client,
            final @Nullable String userAgent) {
        Objects.requireNonNull(zone, "zone must not be null");
        Objects.requireNonNull(receivedAt, "receivedAt must not be null");
        final LocalDate localDate = LocalDate.ofInstant(receivedAt, zone);
        final long today = of(siteId, localDate, client, userAgent);
        final Visitor visitor = new Visitor(siteId, today);
        long visitorId = today;
        final CarriedOver carried = carriedOver.getIfPresent(visitor);
        if (carried != null && active(carried.lastSeen(), receivedAt)) {
            visitorId = carried.visitorId();
        } else if (receivedAt.isBefore(localDate.atStartOfDay(zone).toInstant().plus(CARRY_OVER))
                && sitesActiveBeforeMidnight.getIfPresent(siteId) != null) {
            final long yesterday = of(siteId, localDate.minusDays(1), client, userAgent);
            final Instant lastSeen = activeBeforeMidnight.getIfPresent(new Visitor(siteId, yesterday));
            if (lastSeen != null && active(lastSeen, receivedAt)) {
                visitorId = yesterday;
            }
        }
        if (visitorId != today) {
            carriedOver.put(visitor, new CarriedOver(visitorId, receivedAt));
        }
        if (!receivedAt.isBefore(localDate.plusDays(1).atStartOfDay(zone).toInstant().minus(CARRY_OVER))) {
            activeBeforeMidnight.put(new Visitor(siteId, visitorId), receivedAt);
            sitesActiveBeforeMidnight.put(siteId, Boolean.TRUE);
        }
        return visitorId;
    }

    /** Whether an event at {@code at} continues a visit whose last event was at {@code lastSeen}. */
    private static boolean active(final Instant lastSeen, final Instant at) {
        return Duration.between(lastSeen, at).abs().compareTo(CARRY_OVER) <= 0;
    }

    /**
     * Hashes a visitor for a local date, without the midnight carry-over.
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

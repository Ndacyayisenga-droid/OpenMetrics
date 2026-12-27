package com.openmetrics;

import java.net.InetAddress;
import org.jspecify.annotations.Nullable;
import java.util.Arrays;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * An IP address range in CIDR notation, for example {@code 10.0.0.0/8} or {@code fc00::/7}; a single address without
 * prefix length is a range of one. Parsed without name lookups: only IP address literals are accepted.
 */
public final class AddressRange {

    /** An IPv4 address in dotted-quad form, without leading zeros (which some parsers read as octal). */
    private static final Pattern IPV4 = Pattern.compile(
            "^((25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])\\.){3}(25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])$");

    private final byte[] network;

    private final int prefixLength;

    private AddressRange(final byte[] network, final int prefixLength) {
        this.network = network;
        this.prefixLength = prefixLength;
    }

    /**
     * Parses a range.
     *
     * @param cidr an IP address literal with an optional {@code /prefix-length}
     * @return the range
     * @throws IllegalArgumentException if the text is not an IP address literal or the prefix length is out of range
     */
    public static AddressRange parse(final String cidr) {
        Objects.requireNonNull(cidr, "cidr must not be null");
        final String text = cidr.strip();
        final int slash = text.indexOf('/');
        final InetAddress address = literal(slash < 0 ? text : text.substring(0, slash));
        if (address == null) {
            throw new IllegalArgumentException("Not an IP address range: " + cidr);
        }
        final byte[] bytes = address.getAddress();
        final int bits = bytes.length * 8;
        final int prefixLength;
        try {
            prefixLength = slash < 0 ? bits : Integer.parseInt(text.substring(slash + 1));
        } catch (final NumberFormatException exception) {
            throw new IllegalArgumentException("Not an IP address range: " + cidr, exception);
        }
        if (prefixLength < 0 || prefixLength > bits) {
            throw new IllegalArgumentException("Prefix length out of range: " + cidr);
        }
        return new AddressRange(mask(bytes, prefixLength), prefixLength);
    }

    /**
     * Parses an IP address literal strictly: IPv4 only in dotted-quad form (not {@code 10.0.0} or {@code 127.1},
     * which {@link InetAddress#ofLiteral} also accepts), IPv6 in any standard form, without zone. Never looks up a
     * name.
     *
     * @param text the literal
     * @return the address, or {@code null} if the text is not an IP address
     */
    public static @Nullable InetAddress literal(final String text) {
        Objects.requireNonNull(text, "text must not be null");
        if (text.indexOf(':') < 0 ? !IPV4.matcher(text).matches() : text.indexOf('%') >= 0) {
            return null;
        }
        try {
            return InetAddress.ofLiteral(text);
        } catch (final IllegalArgumentException exception) {
            return null;
        }
    }

    /**
     * Returns whether the address is in this range. An IPv4 address is never in an IPv6 range, nor the reverse.
     *
     * @param address the address
     * @return {@code true} if the address is in the range
     */
    public boolean contains(final InetAddress address) {
        Objects.requireNonNull(address, "address must not be null");
        final byte[] bytes = address.getAddress();
        return bytes.length == network.length && Arrays.equals(mask(bytes, prefixLength), network);
    }

    /**
     * The range in canonical CIDR notation, with the host bits cleared, for example {@code 10.0.0.0/8} for
     * {@code 10.1.2.3/8}, or {@code 192.0.2.7/32} for a single address.
     *
     * @return the canonical notation
     */
    public String cidr() {
        return (network.length == 4 ? ipv4(network) : ipv6(network)) + "/" + prefixLength;
    }

    private static String ipv4(final byte[] address) {
        return (address[0] & 0xFF) + "." + (address[1] & 0xFF) + "." + (address[2] & 0xFF) + "." + (address[3] & 0xFF);
    }

    /** An IPv6 address in the recommended text form (RFC 5952): the longest run of two or more zero groups as ::. */
    private static String ipv6(final byte[] address) {
        final int[] groups = new int[8];
        for (int i = 0; i < 8; i++) {
            groups[i] = (address[2 * i] & 0xFF) << 8 | address[2 * i + 1] & 0xFF;
        }
        int bestStart = -1;
        int bestLength = 1;
        for (int i = 0; i < 8;) {
            if (groups[i] != 0) {
                i++;
                continue;
            }
            int end = i;
            while (end < 8 && groups[end] == 0) {
                end++;
            }
            if (end - i > bestLength) {
                bestStart = i;
                bestLength = end - i;
            }
            i = end;
        }
        final StringBuilder text = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            if (i == bestStart) {
                text.append("::");
                i += bestLength - 1;
                continue;
            }
            if (!text.isEmpty() && text.charAt(text.length() - 1) != ':') {
                text.append(':');
            }
            text.append(Integer.toHexString(groups[i]));
        }
        return text.toString();
    }

    private static byte[] mask(final byte[] address, final int prefixLength) {
        final byte[] masked = address.clone();
        for (int i = 0; i < masked.length; i++) {
            final int bitsInByte = Math.clamp(prefixLength - i * 8L, 0, 8);
            masked[i] &= (byte) (0xFF << (8 - bitsInByte));
        }
        return masked;
    }

    @Override
    public boolean equals(final Object other) {
        return other instanceof AddressRange range && prefixLength == range.prefixLength
                && Arrays.equals(network, range.network);
    }

    @Override
    public int hashCode() {
        return 31 * Arrays.hashCode(network) + prefixLength;
    }

    @Override
    public String toString() {
        return "AddressRange[" + cidr() + "]";
    }
}

package com.openmetrics.ingest;

import com.openmetrics.AddressRange;
import jakarta.servlet.http.HttpServletRequest;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Finds the address of the client that sent a tracking request (docs/ARCHITECTURE.md, section 15.2), for rate
 * limiting and, later, visitor hashing. The address is kept in memory only and never logged or stored.
 *
 * <p>{@code X-Forwarded-For} is read only when the connection comes from a trusted proxy
 * ({@link IngestProperties#trustedProxies()}). Then the header is read from the right, the end the proxies append
 * to, and the client is the right-most address that is not a trusted proxy. Anything left of it was written by the
 * client and is ignored, so a client cannot choose its address. Reading also stops at an entry that is not an IP
 * address: the address right of it (a trusted proxy) is then the client. Without a trusted proxy, or without the
 * header, the client is the connection address.
 */
@Component
class ClientAddresses {

    /** The header in which a first-party proxy names the visitor's address (Phase 3, T8). */
    static final String CLIENT_IP_HEADER = "X-OM-Client-IP";

    /** Used when the connection address is not an IP address (never with Tomcat over TCP). */
    private static final InetAddress UNKNOWN = Inet4Address.ofLiteral("0.0.0.0");

    private final List<AddressRange> trusted;

    ClientAddresses(final IngestProperties properties) {
        Objects.requireNonNull(properties, "properties must not be null");
        this.trusted = properties.trustedProxies().stream().map(AddressRange::parse).toList();
    }

    /**
     * Returns the client address of a request.
     *
     * @param request the request
     * @return the client's IP address
     */
    InetAddress of(final HttpServletRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        final @Nullable InetAddress remote = literal(request.getRemoteAddr());
        if (remote == null) {
            return UNKNOWN;
        }
        if (!isTrusted(remote)) {
            return remote;
        }
        final List<String> hops = new ArrayList<>();
        for (final String header : Collections.list(request.getHeaders("X-Forwarded-For"))) {
            for (final String hop : header.split(",")) {
                if (!hop.isBlank()) {
                    hops.add(hop);
                }
            }
        }
        InetAddress client = remote;
        for (final String hop : hops.reversed()) {
            final @Nullable InetAddress address = literal(hop);
            if (address == null) {
                return client;
            }
            client = address;
            if (!isTrusted(address)) {
                return address;
            }
        }
        return client;
    }

    /**
     * Returns the visitor address that a first-party proxy forwarded (Phase 3, T8) in {@value #CLIENT_IP_HEADER}.
     * Call it only once the proxy has proven itself with its key: the header is whatever the proxy wrote. Not
     * {@code X-Forwarded-For}, because the reverse proxy in front of ingest replaces that header when it does not
     * trust its sender. Falls back to {@link #of} if the header is missing or not an IP address.
     *
     * @param request a request sent by a first-party proxy
     * @return the visitor's IP address, or the proxy's if it forwarded none
     */
    InetAddress forwarded(final HttpServletRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        final @Nullable InetAddress visitor = literal(request.getHeader(CLIENT_IP_HEADER));
        return visitor != null ? visitor : of(request);
    }

    private boolean isTrusted(final InetAddress address) {
        for (final AddressRange range : trusted) {
            if (range.contains(address)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Parses an address as proxies write it: an IP address literal, optionally with a port ({@code 1.2.3.4:5678},
     * {@code [2001:db8::1]:5678}). Never looks up a name.
     *
     * @param text the address
     * @return the address, or {@code null} if the text is not an IP address
     */
    static @Nullable InetAddress literal(final @Nullable String text) {
        if (text == null) {
            return null;
        }
        String address = text.strip();
        if (address.startsWith("[")) {
            final int close = address.indexOf(']');
            if (close < 0) {
                return null;
            }
            final String rest = address.substring(close + 1);
            if (!rest.isEmpty() && !(rest.startsWith(":") && isPort(rest.substring(1)))) {
                return null;
            }
            address = address.substring(1, close);
        } else if (address.indexOf(':') == address.lastIndexOf(':') && address.indexOf(':') > 0) {
            // One colon: an IPv4 address with a port (an IPv6 address has at least two).
            if (!isPort(address.substring(address.indexOf(':') + 1))) {
                return null;
            }
            address = address.substring(0, address.indexOf(':'));
        }
        return AddressRange.literal(address);
    }

    private static boolean isPort(final String text) {
        return text.matches("[0-9]{1,5}") && Integer.parseInt(text) <= 65_535;
    }
}

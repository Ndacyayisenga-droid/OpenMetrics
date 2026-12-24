package com.openmetrics.ingest;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Writes {@code src/test/resources/geoip/OpenMetrics-City-Test.mmdb}: a small GeoIP database in MaxMind DB format
 * (version 2) with the layout of DB-IP IP to City Lite and MaxMind GeoLite2 City ({@code country.iso_code},
 * {@code subdivisions[].names.en}, {@code city.names.en}), for the networks of the test visitors. No city database
 * with an open licence is small enough to commit, so this one is written here; {@code TestCityDatabaseTests} fails
 * when the committed file is not what this class writes. Run {@link #main} after changing {@link #NETWORKS}.
 */
final class TestCityDatabase {

    /** The committed file. */
    static final Path FILE = Path.of("src/test/resources/geoip/OpenMetrics-City-Test.mmdb");

    /**
     * A network of the database.
     *
     * @param network the first address
     * @param prefix the prefix length, for an IPv4 network out of 32
     * @param country the ISO code, or {@code null} for a record without a country
     * @param region the English name of the first subdivision, or {@code null}
     * @param city the English name of the city, or {@code null}
     */
    record Network(String network, int prefix, @Nullable String country, @Nullable String region,
            @Nullable String city) {
    }

    /** The networks: those of the test visitors (tools/golden), and some without region, city or country. */
    static final List<Network> NETWORKS = List.of(
            new Network("81.2.69.0", 24, "GB", "England", "London"),
            new Network("89.160.20.0", 24, "SE", "Östergötland County", "Linköping"),
            new Network("216.160.83.0", 24, "US", "Washington", "Milton"),
            new Network("175.16.199.0", 24, "CN", null, null),
            new Network("2001:218::", 32, "JP", "Tokyo", null),
            new Network("214.1.1.0", 24, null, null, null));

    private TestCityDatabase() {
    }

    /** Writes the committed file. */
    static void main(final String[] args) throws IOException {
        Files.write(FILE, bytes());
    }

    /** The database. */
    static byte[] bytes() throws IOException {
        final ByteArrayOutputStream data = new ByteArrayOutputStream();
        final Node root = new Node();
        for (final Network network : NETWORKS) {
            final int offset = data.size();
            data.write(encode(record(network)));
            // An IPv6 tree: IPv4 networks are under ::/96, where readers look IPv4 addresses up.
            final byte[] address = InetAddress.ofLiteral(network.network()).getAddress();
            final byte[] bits = new byte[16];
            System.arraycopy(address, 0, bits, 16 - address.length, address.length);
            insert(root, bits, (address.length == 4 ? 96 : 0) + network.prefix(), offset);
        }
        final List<Node> nodes = new ArrayList<>();
        number(root, nodes);
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (final Node node : nodes) {
            out.write(record24(node.left, nodes.size()));
            out.write(record24(node.right, nodes.size()));
        }
        // The data section follows 16 bytes of zeros.
        out.write(new byte[16]);
        out.write(data.toByteArray());
        out.write(new byte[] {(byte) 0xAB, (byte) 0xCD, (byte) 0xEF});
        out.write("MaxMind.com".getBytes(StandardCharsets.US_ASCII));
        final Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("node_count", new UInt32(nodes.size()));
        metadata.put("record_size", new UInt16(24));
        metadata.put("ip_version", new UInt16(6));
        metadata.put("database_type", "OpenMetrics-City-Test");
        metadata.put("languages", List.of("en"));
        metadata.put("binary_format_major_version", new UInt16(2));
        metadata.put("binary_format_minor_version", new UInt16(0));
        metadata.put("build_epoch", new UInt64(1_798_675_200L));
        metadata.put("description", Map.of("en", "Open Metrics test data"));
        out.write(encode(metadata));
        return out.toByteArray();
    }

    private static Map<String, Object> record(final Network network) {
        final Map<String, Object> record = new LinkedHashMap<>();
        if (network.city() != null) {
            record.put("city", Map.of("names", Map.of("en", network.city())));
        }
        if (network.country() != null) {
            record.put("country", Map.of("iso_code", network.country()));
        }
        if (network.region() != null) {
            record.put("subdivisions", List.of(Map.of("names", Map.of("en", network.region()))));
        }
        return record;
    }

    /** A node of the search tree; a child is a {@link Node}, a data offset ({@link Integer}) or {@code null}. */
    private static final class Node {
        private @Nullable Object left;
        private @Nullable Object right;
        private int number;
    }

    private static void insert(final Node root, final byte[] bits, final int prefix, final int offset) {
        Node node = root;
        for (int bit = 0; bit < prefix; bit++) {
            final boolean one = (bits[bit / 8] >> (7 - bit % 8) & 1) == 1;
            final boolean last = bit == prefix - 1;
            final Object child = one ? node.right : node.left;
            final Object next = last ? Integer.valueOf(offset) : child instanceof Node existing ? existing : new Node();
            if (one) {
                node.right = next;
            } else {
                node.left = next;
            }
            if (!last) {
                node = (Node) next;
            }
        }
    }

    private static void number(final Node node, final List<Node> nodes) {
        node.number = nodes.size();
        nodes.add(node);
        for (final Object child : new Object[] {node.left, node.right}) {
            if (child instanceof Node next) {
                number(next, nodes);
            }
        }
    }

    /** A record of 24 bits: a node's number, the node count for no data, or the node count + 16 + a data offset. */
    private static byte[] record24(final @Nullable Object child, final int nodeCount) {
        final int value = child instanceof Node node ? node.number
                : child instanceof Integer offset ? nodeCount + 16 + offset : nodeCount;
        return new byte[] {(byte) (value >> 16), (byte) (value >> 8), (byte) value};
    }

    private record UInt16(int value) {
    }

    private record UInt32(long value) {
    }

    private record UInt64(long value) {
    }

    /** The MaxMind DB data encoding of maps, arrays, UTF-8 strings and unsigned integers. */
    private static byte[] encode(final Object value) throws IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        switch (value) {
            case final String text -> {
                final byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
                control(out, 2, bytes.length);
                out.write(bytes);
            }
            case final Map<?, ?> map -> {
                control(out, 7, map.size());
                for (final Map.Entry<?, ?> entry : map.entrySet()) {
                    out.write(encode(entry.getKey()));
                    out.write(encode(entry.getValue()));
                }
            }
            case final List<?> list -> {
                control(out, 11, list.size());
                for (final Object item : list) {
                    out.write(encode(item));
                }
            }
            case final UInt16 number -> unsigned(out, 5, number.value());
            case final UInt32 number -> unsigned(out, 6, number.value());
            case final UInt64 number -> unsigned(out, 9, number.value());
            default -> throw new IllegalArgumentException("Cannot encode " + value.getClass());
        }
        return out.toByteArray();
    }

    private static void unsigned(final ByteArrayOutputStream out, final int type, final long value) {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (int shift = 56; shift >= 0; shift -= 8) {
            if (bytes.size() > 0 || (value >> shift & 0xFF) != 0) {
                bytes.write((int) (value >> shift & 0xFF));
            }
        }
        control(out, type, bytes.size());
        out.writeBytes(bytes.toByteArray());
    }

    /** The control byte: the type in the top 3 bits (0 and an extra byte for types over 7) and a size under 29. */
    private static void control(final ByteArrayOutputStream out, final int type, final int size) {
        if (size >= 29) {
            throw new IllegalArgumentException("Sizes from 29 need the long size form, which this writer lacks");
        }
        if (type <= 7) {
            out.write(type << 5 | size);
        } else {
            out.write(size);
            out.write(type - 7);
        }
    }
}

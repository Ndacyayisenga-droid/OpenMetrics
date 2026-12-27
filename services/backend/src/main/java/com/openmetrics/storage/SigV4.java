package com.openmetrics.storage;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.stream.Collectors;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * AWS Signature Version 4 for S3, the signing every S3-compatible store accepts: request headers
 * ({@link #authorization}) and presigned URLs ({@link #presign}). The payload is not signed
 * ({@code UNSIGNED-PAYLOAD}); TLS protects it.
 */
final class SigV4 {

    static final String UNSIGNED_PAYLOAD = "UNSIGNED-PAYLOAD";

    private static final String ALGORITHM = "AWS4-HMAC-SHA256";

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
            .withZone(ZoneOffset.UTC);

    private final String region;

    private final String accessKeyId;

    private final String secretAccessKey;

    SigV4(final String region, final String accessKeyId, final String secretAccessKey) {
        this.region = Objects.requireNonNull(region, "region must not be null");
        this.accessKeyId = Objects.requireNonNull(accessKeyId, "accessKeyId must not be null");
        this.secretAccessKey = Objects.requireNonNull(secretAccessKey, "secretAccessKey must not be null");
    }

    /**
     * The headers that sign a request: {@code x-amz-date}, {@code x-amz-content-sha256} and {@code Authorization}.
     * The {@code Host} header, which the HTTP client sets from the URL, is signed too.
     *
     * @param method the HTTP method
     * @param url the URL, with its query already encoded
     * @param now the signing time
     * @return the headers to send
     */
    Map<String, String> authorization(final String method, final URI url, final Instant now) {
        final String dateTime = DATE_TIME.format(now);
        final SortedMap<String, String> headers = new TreeMap<>();
        headers.put("host", host(url));
        headers.put("x-amz-content-sha256", UNSIGNED_PAYLOAD);
        headers.put("x-amz-date", dateTime);
        final String signedHeaders = String.join(";", headers.keySet());
        final String canonical = canonicalRequest(method, url.getRawPath(), canonicalQuery(url.getRawQuery()),
                headers, signedHeaders);
        final String signature = signature(dateTime, canonical);
        return Map.of("x-amz-date", dateTime, "x-amz-content-sha256", UNSIGNED_PAYLOAD,
                "Authorization", ALGORITHM + " Credential=" + accessKeyId + "/" + scope(dateTime)
                        + ", SignedHeaders=" + signedHeaders + ", Signature=" + signature);
    }

    /**
     * A URL that allows one GET of an object without credentials until it expires.
     *
     * @param url the object's URL, with any extra query (such as {@code response-content-disposition}) encoded
     * @param now the signing time
     * @param expiresInSeconds how long the URL is valid, 1 to 604800 seconds (7 days)
     * @return the signed URL
     */
    URI presign(final URI url, final Instant now, final long expiresInSeconds) {
        return presign("GET", url, now, expiresInSeconds, Map.of());
    }

    /**
     * A URL that allows one request without credentials until it expires.
     *
     * @param method the request's method, such as {@code PUT}
     * @param url the object's URL, with any extra query encoded
     * @param now the signing time
     * @param expiresInSeconds how long the URL is valid, 1 to 604800 seconds (7 days)
     * @param headers headers the request must send with exactly these values besides {@code host}, such as
     *     {@code content-length}; names in lower case
     * @return the signed URL
     */
    URI presign(final String method, final URI url, final Instant now, final long expiresInSeconds,
            final Map<String, String> headers) {
        if (expiresInSeconds < 1 || expiresInSeconds > 604_800) {
            throw new IllegalArgumentException("A presigned URL is valid between 1 second and 7 days");
        }
        final SortedMap<String, String> signed = new TreeMap<>(headers);
        signed.put("host", host(url));
        final String signedHeaders = String.join(";", signed.keySet());
        final String dateTime = DATE_TIME.format(now);
        final SortedMap<String, String> query = new TreeMap<>(parse(url.getRawQuery()));
        query.put("X-Amz-Algorithm", ALGORITHM);
        query.put("X-Amz-Credential", encode(accessKeyId + "/" + scope(dateTime)));
        query.put("X-Amz-Date", dateTime);
        query.put("X-Amz-Expires", Long.toString(expiresInSeconds));
        query.put("X-Amz-SignedHeaders", encode(signedHeaders));
        final String canonicalQuery = join(query);
        final String canonical = canonicalRequest(method, url.getRawPath(), canonicalQuery, signed, signedHeaders);
        return URI.create(url.getScheme() + "://" + url.getRawAuthority() + url.getRawPath() + "?" + canonicalQuery
                + "&X-Amz-Signature=" + signature(dateTime, canonical));
    }

    /** RFC 3986 percent-encoding as SigV4 wants it: only unreserved characters stay as they are. */
    static String encode(final String value) {
        final StringBuilder encoded = new StringBuilder();
        for (final byte b : value.getBytes(StandardCharsets.UTF_8)) {
            final char c = (char) (b & 0xff);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '_'
                    || c == '.' || c == '~') {
                encoded.append(c);
            } else {
                encoded.append('%').append(HexFormat.of().withUpperCase().toHexDigits(b));
            }
        }
        return encoded.toString();
    }

    /** Encodes each segment of an object key, keeping the slashes. */
    static String encodePath(final String key) {
        return Arrays.stream(key.split("/", -1)).map(SigV4::encode).collect(Collectors.joining("/"));
    }

    private String canonicalRequest(final String method, final String rawPath, final String canonicalQuery,
            final SortedMap<String, String> headers, final String signedHeaders) {
        final String canonicalHeaders = headers.entrySet().stream()
                .map(header -> header.getKey() + ":" + header.getValue().strip() + "\n")
                .collect(Collectors.joining());
        return method + "\n" + (rawPath == null || rawPath.isEmpty() ? "/" : rawPath) + "\n" + canonicalQuery + "\n"
                + canonicalHeaders + "\n" + signedHeaders + "\n" + UNSIGNED_PAYLOAD;
    }

    private String signature(final String dateTime, final String canonicalRequest) {
        final String stringToSign = ALGORITHM + "\n" + dateTime + "\n" + scope(dateTime) + "\n"
                + HexFormat.of().formatHex(sha256(canonicalRequest));
        byte[] key = hmac(("AWS4" + secretAccessKey).getBytes(StandardCharsets.UTF_8), dateTime.substring(0, 8));
        key = hmac(key, region);
        key = hmac(key, "s3");
        key = hmac(key, "aws4_request");
        return HexFormat.of().formatHex(hmac(key, stringToSign));
    }

    private String scope(final String dateTime) {
        return dateTime.substring(0, 8) + "/" + region + "/s3/aws4_request";
    }

    /** The query, already encoded in the URL, sorted by name as SigV4 requires. */
    private static String canonicalQuery(final String rawQuery) {
        return join(new TreeMap<>(parse(rawQuery)));
    }

    private static SortedMap<String, String> parse(final String rawQuery) {
        final SortedMap<String, String> query = new TreeMap<>();
        if (rawQuery != null && !rawQuery.isEmpty()) {
            for (final String pair : rawQuery.split("&")) {
                final int equals = pair.indexOf('=');
                query.put(equals < 0 ? pair : pair.substring(0, equals), equals < 0 ? "" : pair.substring(equals + 1));
            }
        }
        return query;
    }

    private static String join(final SortedMap<String, String> query) {
        return query.entrySet().stream().map(entry -> entry.getKey() + "=" + entry.getValue())
                .collect(Collectors.joining("&"));
    }

    private static String host(final URI url) {
        return url.getPort() == -1 ? url.getHost() : url.getHost() + ":" + url.getPort();
    }

    private static byte[] sha256(final String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static byte[] hmac(final byte[] key, final String value) {
        try {
            final Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
        } catch (final NoSuchAlgorithmException | InvalidKeyException exception) {
            throw new IllegalStateException(exception);
        }
    }
}

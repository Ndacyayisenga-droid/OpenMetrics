package com.openmetrics.billing;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.jspecify.annotations.Nullable;

/**
 * Checks the {@code Stripe-Signature} header of a webhook request (https://docs.stripe.com/webhooks#verify-manually):
 * {@code t=<unix seconds>,v1=<hex HMAC-SHA256 of "t.body" with the signing secret>}, possibly with several {@code v1}
 * values while a secret is rolled. A signature older or newer than the tolerance is refused, so a captured request
 * cannot be replayed later.
 */
final class StripeSignature {

    private StripeSignature() {
    }

    /**
     * Whether the header is a valid, recent signature of the body.
     *
     * @param body the request body, as received
     * @param header the {@code Stripe-Signature} header, or null
     * @param secret the webhook endpoint's signing secret
     * @param now the time
     * @param tolerance how far the signature's time may be from now
     * @return true if it is valid
     */
    static boolean valid(final byte[] body, final @Nullable String header, final String secret, final Instant now,
            final Duration tolerance) {
        if (header == null || header.length() > 2000) {
            return false;
        }
        long timestamp = -1;
        final List<String> signatures = new ArrayList<>();
        for (final String part : header.split(",")) {
            final int equals = part.indexOf('=');
            if (equals < 0) {
                continue;
            }
            final String key = part.substring(0, equals).strip();
            final String value = part.substring(equals + 1).strip();
            if (key.equals("t")) {
                try {
                    timestamp = Long.parseLong(value);
                } catch (final NumberFormatException exception) {
                    return false;
                }
            } else if (key.equals("v1")) {
                signatures.add(value);
            }
        }
        if (timestamp < 0 || signatures.isEmpty()
                || Duration.between(Instant.ofEpochSecond(timestamp), now).abs().compareTo(tolerance) > 0) {
            return false;
        }
        final byte[] expected = sign(timestamp, body, secret);
        for (final String signature : signatures) {
            final byte[] given;
            try {
                given = HexFormat.of().parseHex(signature);
            } catch (final IllegalArgumentException exception) {
                continue;
            }
            if (MessageDigest.isEqual(expected, given)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The signature Stripe makes of a body at a time.
     *
     * @param timestamp the time, in Unix seconds
     * @param body the body
     * @param secret the signing secret
     * @return the HMAC-SHA256
     */
    static byte[] sign(final long timestamp, final byte[] body, final String secret) {
        try {
            final Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
            return mac.doFinal(body);
        } catch (final NoSuchAlgorithmException | InvalidKeyException exception) {
            throw new IllegalStateException("HMAC-SHA256 is not available", exception);
        }
    }

    /**
     * A {@code Stripe-Signature} header for a body, as Stripe sends it; for tests and the local stack.
     *
     * @param timestamp the time, in Unix seconds
     * @param body the body
     * @param secret the signing secret
     * @return the header value
     */
    static String header(final long timestamp, final byte[] body, final String secret) {
        return "t=" + timestamp + ",v1=" + HexFormat.of().formatHex(sign(timestamp, body, secret));
    }
}

package com.openmetrics.keys;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Generates and hashes secret API keys: {@code om_sk_} followed by 40 random letters and digits (about 238 bits),
 * stored only as their SHA-256 hash and their first {@value #PREFIX_LENGTH} characters (section 10.2).
 */
final class ApiKeySecrets {

    /** The first characters of the secret that identify a key in lists. */
    static final int PREFIX_LENGTH = 14;

    /** The start of every secret. */
    static final String START = "om_sk_";

    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";

    private static final int LENGTH = 40;

    private static final Pattern FORMAT = Pattern.compile("^om_sk_[A-Za-z0-9]{40}$");

    private static final SecureRandom RANDOM = new SecureRandom();

    private ApiKeySecrets() {
    }

    /**
     * Returns a new secret.
     *
     * @return the secret, for example {@code om_sk_7Hq2LmZ9...}
     */
    static String newSecret() {
        final StringBuilder secret = new StringBuilder(START.length() + LENGTH).append(START);
        for (int i = 0; i < LENGTH; i++) {
            secret.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return secret.toString();
    }

    /**
     * Whether a presented value has the format of a secret, so malformed values are refused without a lookup.
     *
     * @param value the presented value
     * @return {@code true} for {@code om_sk_} and 40 letters and digits
     */
    static boolean isWellFormed(final String value) {
        return FORMAT.matcher(Objects.requireNonNull(value, "value must not be null")).matches();
    }

    /**
     * Returns the part of a secret that is stored to identify its key.
     *
     * @param secret a well-formed secret
     * @return its first {@value #PREFIX_LENGTH} characters
     */
    static String prefix(final String secret) {
        return secret.substring(0, PREFIX_LENGTH);
    }

    /**
     * Returns the SHA-256 hash of a secret, the only form in which it is stored.
     *
     * @param secret the secret
     * @return 32 bytes
     */
    static byte[] hash(final String secret) {
        Objects.requireNonNull(secret, "secret must not be null");
        try {
            return MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.US_ASCII));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}

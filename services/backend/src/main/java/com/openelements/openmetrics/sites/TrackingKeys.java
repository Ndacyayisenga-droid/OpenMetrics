package com.openelements.openmetrics.sites;

import java.security.SecureRandom;

/**
 * Generates public tracking keys ({@code om_pk_} followed by 32 random letters and digits, section 10.2). Keys are
 * identifiers, not secrets, but unguessable, so sites cannot be enumerated.
 */
final class TrackingKeys {

    private static final String PREFIX = "om_pk_";

    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";

    private static final int LENGTH = 32;

    private static final SecureRandom RANDOM = new SecureRandom();

    private TrackingKeys() {
    }

    /**
     * Returns a new key.
     *
     * @return the key, for example {@code om_pk_3fK9...}
     */
    static String newKey() {
        final StringBuilder key = new StringBuilder(PREFIX.length() + LENGTH).append(PREFIX);
        for (int i = 0; i < LENGTH; i++) {
            key.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return key.toString();
    }
}

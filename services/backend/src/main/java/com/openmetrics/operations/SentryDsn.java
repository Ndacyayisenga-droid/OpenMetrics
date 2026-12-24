package com.openmetrics.operations;

import java.net.URI;
import java.util.Objects;

/**
 * A Sentry DSN, {@code <scheme>://<public key>@<host>[:<port>][/<path>]/<project id>}, and the envelope endpoint it
 * names ({@code <scheme>://<host>[:<port>][/<path>]/api/<project id>/envelope/}).
 *
 * @param envelopeEndpoint where events are sent
 * @param publicKey the key that identifies the client; not a secret, but kept out of logs anyway
 */
record SentryDsn(URI envelopeEndpoint, String publicKey) {

    SentryDsn {
        Objects.requireNonNull(envelopeEndpoint, "envelopeEndpoint must not be null");
        Objects.requireNonNull(publicKey, "publicKey must not be null");
    }

    /**
     * Reads a DSN.
     *
     * @param dsn the DSN
     * @return the endpoint and key
     * @throws IllegalArgumentException if it is not a DSN
     */
    static SentryDsn parse(final String dsn) {
        Objects.requireNonNull(dsn, "dsn must not be null");
        final URI uri = URI.create(dsn.trim());
        final String path = uri.getRawPath() == null ? "" : uri.getRawPath().replaceAll("/+$", "");
        final int slash = path.lastIndexOf('/');
        if (!("https".equals(uri.getScheme()) || "http".equals(uri.getScheme())) || uri.getHost() == null
                || uri.getRawUserInfo() == null || uri.getRawUserInfo().isBlank() || slash < 0
                || path.substring(slash + 1).isEmpty()) {
            throw new IllegalArgumentException("The error tracking DSN must look like https://<key>@<host>/<project>");
        }
        final String key = uri.getRawUserInfo().split(":", 2)[0];
        final String port = uri.getPort() == -1 ? "" : ":" + uri.getPort();
        return new SentryDsn(URI.create(uri.getScheme() + "://" + uri.getHost() + port + path.substring(0, slash)
                + "/api/" + path.substring(slash + 1) + "/envelope/"), key);
    }

    @Override
    public String toString() {
        return "SentryDsn[envelopeEndpoint=" + envelopeEndpoint + "]";
    }
}

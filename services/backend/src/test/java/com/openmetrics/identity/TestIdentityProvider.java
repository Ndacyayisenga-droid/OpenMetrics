package com.openmetrics.identity;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import tools.jackson.databind.json.JsonMapper;

/**
 * A minimal OIDC provider for tests: serves its signing keys ({@code /jwks}) and a userinfo endpoint
 * ({@code /userinfo}) on a random local port, and issues RS256-signed access tokens.
 *
 * <p>Userinfo answers per subject with the claims registered by {@link #userinfo(String, Map)}, or with
 * {@code 500} for subjects registered with {@link #failUserinfo(String)}.
 */
public final class TestIdentityProvider {

    public static final String ISSUER = "https://issuer.test";

    public static final String AUDIENCE = "project-under-test";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final RSAKey key;

    private final HttpServer server;

    private final Map<String, Map<String, Object>> userinfo = new ConcurrentHashMap<>();

    private final Map<String, AtomicInteger> userinfoCalls = new ConcurrentHashMap<>();

    public TestIdentityProvider() {
        try {
            key = new RSAKeyGenerator(2048).keyID("test-key").generate();
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (final JOSEException exception) {
            throw new IllegalStateException(exception);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        server.createContext("/jwks", exchange ->
                respond(exchange, 200, new JWKSet(key.toPublicJWK()).toString()));
        server.createContext("/userinfo", this::userinfo);
        server.start();
    }

    /** The base URL of the server. */
    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** Registers the userinfo claims of a subject. */
    public void userinfo(final String subject, final Map<String, Object> claims) {
        userinfo.put(subject, Map.copyOf(claims));
    }

    /** Makes userinfo answer {@code 500} for a subject. */
    void failUserinfo(final String subject) {
        userinfo.remove(subject);
    }

    /** How often userinfo was called for a subject. */
    int userinfoCalls(final String subject) {
        return userinfoCalls.getOrDefault(subject, new AtomicInteger()).get();
    }

    /** A valid access token for a subject. */
    public String token(final String subject) {
        return token(subject, ISSUER, List.of("client-id", AUDIENCE), Duration.ofMinutes(5), key);
    }

    /** A valid access token for a subject with another audience and more claims, such as a staff token. */
    public String token(final String subject, final List<String> audience, final Map<String, Object> extraClaims) {
        return token(subject, ISSUER, audience, Duration.ofMinutes(5), key, extraClaims);
    }

    /** An access token with the given issuer, audience and remaining lifetime, signed with the given key. */
    String token(final String subject, final String issuer, final List<String> audience, final Duration lifetime,
            final RSAKey signingKey) {
        return token(subject, issuer, audience, lifetime, signingKey, Map.of());
    }

    private static String token(final String subject, final String issuer, final List<String> audience,
            final Duration lifetime, final RSAKey signingKey, final Map<String, Object> extraClaims) {
        final Instant now = Instant.now();
        final JWTClaimsSet.Builder builder = new JWTClaimsSet.Builder();
        extraClaims.forEach(builder::claim);
        final JWTClaimsSet claims = builder
                .issuer(issuer)
                .subject(subject)
                .audience(audience)
                .issueTime(Date.from(now.minusSeconds(60)))
                .notBeforeTime(Date.from(now.minusSeconds(60)))
                .expirationTime(Date.from(now.plus(lifetime)))
                .jwtID(UUID.randomUUID().toString())
                .build();
        final SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signingKey.getKeyID()).build(), claims);
        try {
            jwt.sign(new RSASSASigner(signingKey));
        } catch (final JOSEException exception) {
            throw new IllegalStateException(exception);
        }
        return jwt.serialize();
    }

    /** A valid ID token for a subject: signed with the provider's key and with the project in its audience. */
    String idToken(final String subject) {
        final Instant now = Instant.now();
        final JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .subject(subject)
                .audience(List.of("client-id", AUDIENCE))
                .issueTime(Date.from(now.minusSeconds(60)))
                .expirationTime(Date.from(now.plus(Duration.ofMinutes(5))))
                .claim("azp", "client-id")
                .claim("at_hash", "x4Pf3kZ0QmS9aQ1lVt7Rjw")
                .claim("email", subject + "@example.com")
                .build();
        final SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
        try {
            jwt.sign(new RSASSASigner(key));
        } catch (final JOSEException exception) {
            throw new IllegalStateException(exception);
        }
        return jwt.serialize();
    }

    /** The provider's signing key. */
    RSAKey key() {
        return key;
    }

    /** A key the provider does not publish. */
    static RSAKey foreignKey() {
        try {
            return new RSAKeyGenerator(2048).keyID("test-key").generate();
        } catch (final JOSEException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private void userinfo(final HttpExchange exchange) throws IOException {
        final String authorization = exchange.getRequestHeaders().getFirst("Authorization");
        final String subject;
        try {
            subject = SignedJWT.parse(authorization.substring("Bearer ".length())).getJWTClaimsSet().getSubject();
        } catch (final ParseException | RuntimeException exception) {
            respond(exchange, 401, "{}");
            return;
        }
        userinfoCalls.computeIfAbsent(subject, ignored -> new AtomicInteger()).incrementAndGet();
        final Map<String, Object> claims = userinfo.get(subject);
        if (claims == null) {
            respond(exchange, 500, "{}");
            return;
        }
        respond(exchange, 200, JSON.writeValueAsString(claims));
    }

    private static void respond(final HttpExchange exchange, final int status, final String body) throws IOException {
        final byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}

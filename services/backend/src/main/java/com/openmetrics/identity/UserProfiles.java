package com.openmetrics.identity;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Maps access tokens to application profiles (ADR 010, docs/ARCHITECTURE.md section 5.6).
 *
 * <p>A user is identified by the token's issuer and subject. On the first request the profile is created from
 * the identity provider's userinfo endpoint (email, name, locale); afterwards the stored profile is used and
 * refreshed from the provider once {@link IdentityProperties#profileRefreshInterval()} has passed, so a changed
 * email or name reaches Open Metrics. Accounts whose email address is not verified are refused, and so are accounts
 * whose deletion was requested ({@link #disable}).
 *
 * <p>Creating a profile publishes {@link UserProfileCreated} in the same transaction.
 */
@Service
public class UserProfiles {

    private static final Logger LOG = LoggerFactory.getLogger(UserProfiles.class);

    private static final Pattern LOCALE = Pattern.compile("^[a-zA-Z]{2,3}(-[a-zA-Z0-9]{2,8})*$");

    private static final String DEFAULT_LOCALE = "en";

    private static final int MAX_EMAIL_LENGTH = 320;

    private static final int MAX_DISPLAY_NAME_LENGTH = 200;

    /** Upper bound for connecting to and reading from the userinfo endpoint, so a slow provider fails fast. */
    private static final Duration USERINFO_TIMEOUT = Duration.ofSeconds(5);

    private static final RowMapper<StoredProfile> STORED = UserProfiles::stored;

    private final JdbcTemplate jdbc;

    private final TransactionTemplate transaction;

    private final ApplicationEventPublisher events;

    private final RestClient restClient;

    private final IdentityProperties properties;

    UserProfiles(final JdbcTemplate jdbc, final PlatformTransactionManager transactionManager,
            final ApplicationEventPublisher events, final IdentityProperties properties) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.transaction = new TransactionTemplate(
                Objects.requireNonNull(transactionManager, "transactionManager must not be null"));
        this.events = Objects.requireNonNull(events, "events must not be null");
        final SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(USERINFO_TIMEOUT);
        requestFactory.setReadTimeout(USERINFO_TIMEOUT);
        this.restClient = RestClient.builder().requestFactory(requestFactory).build();
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
    }

    /**
     * Returns the profile of the user who sent the current request, creating it on the first request.
     *
     * @return the profile
     * @throws IllegalStateException if the current request is not authenticated with an access token
     */
    public UserProfile current() {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof final Jwt token)) {
            throw new IllegalStateException("The current request is not authenticated with an access token");
        }
        return forToken(token);
    }

    /**
     * Returns the profile for a validated access token, creating or refreshing it from the identity provider
     * when needed.
     *
     * @param token the validated access token
     * @return the profile
     */
    UserProfile forToken(final Jwt token) {
        Objects.requireNonNull(token, "token must not be null");
        final String issuer = Objects.requireNonNull(token.getIssuer(), "token has no issuer").toString();
        final String subject = Objects.requireNonNull(token.getSubject(), "token has no subject");
        final Optional<StoredProfile> stored = find(issuer, subject);
        if (stored.isPresent() && stored.get().disabled()) {
            throw new AccountDisabledException();
        }
        if (stored.isPresent() && stored.get().updatedAt().isAfter(Instant.now().minus(properties.profileRefreshInterval()))) {
            return stored.get().profile();
        }
        final Map<String, Object> claims;
        try {
            claims = userinfo(token);
        } catch (final RestClientException exception) {
            if (stored.isPresent()) {
                LOG.warn("Could not refresh a user profile from the identity provider; using the stored one: {}",
                        exception.getMessage());
                return stored.get().profile();
            }
            throw new IdentityProviderUnavailableException("Could not read the user profile from the identity provider",
                    exception);
        }
        if (!Boolean.TRUE.equals(claims.get("email_verified"))) {
            throw new EmailNotVerifiedException();
        }
        final String email = text(claims.get("email"), MAX_EMAIL_LENGTH);
        if (email == null) {
            throw new EmailNotVerifiedException();
        }
        return upsert(issuer, subject, email, text(claims.get("name"), MAX_DISPLAY_NAME_LENGTH), locale(claims.get("locale")));
    }

    /**
     * Blocks a user in the caller's transaction, because the account's deletion was requested: every later request
     * of the user is refused with {@code 403 account_disabled}. The profile is deleted when the deletion runs.
     *
     * @param userId the user
     * @return whether the user was blocked; {@code false} if there is no such user or it is blocked already
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean disable(final UUID userId) {
        Objects.requireNonNull(userId, "userId must not be null");
        return jdbc.update("UPDATE users SET disabled_at = now() WHERE id = ? AND disabled_at IS NULL", userId) == 1;
    }

    /**
     * Unblocks a user whose account deletion was cancelled, in the caller's transaction.
     *
     * @param userId the user
     * @return whether the user was unblocked; {@code false} if there is no such user or it is not blocked
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean enable(final UUID userId) {
        Objects.requireNonNull(userId, "userId must not be null");
        return jdbc.update("UPDATE users SET disabled_at = NULL WHERE id = ? AND disabled_at IS NOT NULL", userId) == 1;
    }

    /**
     * Changes a user's language, which the dashboard falls back to and emails to the user are written in. The
     * identity provider's locale no longer replaces it: that one is only taken when the profile is created.
     *
     * @param userId the user
     * @param locale a language the app has, such as {@code de}
     * @return the profile with the new language
     * @throws IllegalArgumentException if the locale is not a language tag
     * @throws IllegalStateException if there is no such user
     */
    public UserProfile updateLocale(final UUID userId, final String locale) {
        Objects.requireNonNull(userId, "userId must not be null");
        Objects.requireNonNull(locale, "locale must not be null");
        if (!LOCALE.matcher(locale).matches() || locale.length() > 35) {
            throw new IllegalArgumentException("Not a language tag");
        }
        return jdbc.query("""
                UPDATE users SET locale = ? WHERE id = ?
                RETURNING id, email, display_name, locale, created_at, updated_at, disabled_at IS NOT NULL AS disabled
                """, STORED, locale, userId).stream().findFirst().map(StoredProfile::profile)
                .orElseThrow(() -> new IllegalStateException("No such user"));
    }

    private Optional<StoredProfile> find(final String issuer, final String subject) {
        return jdbc.query("""
                SELECT id, email, display_name, locale, created_at, updated_at, disabled_at IS NOT NULL AS disabled
                FROM users WHERE idp_issuer = ? AND idp_subject = ?
                """, STORED, issuer, subject).stream().findFirst();
    }

    private Map<String, Object> userinfo(final Jwt token) {
        final Map<String, Object> claims = restClient.get()
                .uri(properties.userinfoUri())
                .headers(headers -> headers.setBearerAuth(token.getTokenValue()))
                .retrieve()
                .body(new ParameterizedTypeReference<Map<String, Object>>() { });
        if (claims == null) {
            throw new RestClientException("The userinfo endpoint returned no body");
        }
        return claims;
    }

    // Email and name follow the provider; the locale is taken only when the profile is created, because the user
    // chooses the dashboard language in Open Metrics later. `xmax = 0` is true for a row this statement inserted
    // and false for one it updated, so of two concurrent first requests only one announces the new user.
    private UserProfile upsert(final String issuer, final String subject, final String email,
            final @Nullable String displayName, final String locale) {
        return Objects.requireNonNull(transaction.execute(status -> {
            final Upserted upserted = Objects.requireNonNull(jdbc.queryForObject("""
                    INSERT INTO users (idp_issuer, idp_subject, email, display_name, locale)
                    VALUES (?, ?, ?, ?, ?)
                    ON CONFLICT (idp_issuer, idp_subject)
                    DO UPDATE SET email = excluded.email, display_name = excluded.display_name
                    RETURNING id, email, display_name, locale, created_at, updated_at, disabled_at IS NOT NULL AS disabled,
                        xmax = 0 AS inserted
                    """, (row, rowNumber) -> new Upserted(stored(row, rowNumber).profile(), row.getBoolean("inserted")),
                    issuer, subject, email, displayName, locale));
            if (upserted.inserted()) {
                final UserProfile profile = upserted.profile();
                events.publishEvent(new UserProfileCreated(profile.id(), profile.email(), profile.displayName()));
            }
            return upserted.profile();
        }));
    }

    private static @Nullable String text(final @Nullable Object value, final int maxLength) {
        if (!(value instanceof final String text) || text.isBlank()) {
            return null;
        }
        final String trimmed = text.strip();
        return trimmed.length() > maxLength ? trimmed.substring(0, maxLength) : trimmed;
    }

    private static String locale(final @Nullable Object value) {
        return value instanceof final String locale && LOCALE.matcher(locale).matches() && locale.length() <= 35
                ? locale
                : DEFAULT_LOCALE;
    }

    private static StoredProfile stored(final ResultSet row, final int rowNumber) throws SQLException {
        return new StoredProfile(
                new UserProfile(
                        row.getObject("id", UUID.class),
                        row.getString("email"),
                        row.getString("display_name"),
                        row.getString("locale"),
                        row.getTimestamp("created_at").toInstant()),
                row.getTimestamp("updated_at").toInstant(),
                row.getBoolean("disabled"));
    }

    private record StoredProfile(UserProfile profile, Instant updatedAt, boolean disabled) {
    }

    private record Upserted(UserProfile profile, boolean inserted) {
    }
}

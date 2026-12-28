package com.openmetrics.identity;

import java.net.URI;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * {@link IdentityProviderAdmin} for Zitadel, through its v2 user API with a service user's personal access token
 * ({@link IdentityAdminProperties}). An invited address without an account gets one, without a password, and Zitadel
 * emails an invite code with which the person sets up their sign-in and verifies the address. Without admin
 * credentials nothing is called and every invitee signs up themselves.
 *
 * <p>It also reads whether a user has a second factor ({@code ListAuthenticationMethodTypes}), and lists and ends a
 * user's sessions through the v2 session API ({@code ListSessions}, {@code DeleteSession}); the service user needs
 * {@code Org User Manager} for all of it.
 */
@Service
class ZitadelIdentityProviderAdmin implements IdentityProviderAdmin {

    private static final Logger LOG = LoggerFactory.getLogger(ZitadelIdentityProviderAdmin.class);

    /** The application name in Zitadel's invite email. */
    private static final String APPLICATION_NAME = "Open Metrics";

    private static final ParameterizedTypeReference<Map<String, Object>> JSON_OBJECT =
            new ParameterizedTypeReference<>() { };

    /** The method types of {@code ListAuthenticationMethodTypes} that are a second factor; a passkey counts as two. */
    private static final Set<String> SECOND_FACTORS = Set.of(
            "AUTHENTICATION_METHOD_TYPE_PASSKEY",
            "AUTHENTICATION_METHOD_TYPE_TOTP",
            "AUTHENTICATION_METHOD_TYPE_U2F",
            "AUTHENTICATION_METHOD_TYPE_OTP_SMS",
            "AUTHENTICATION_METHOD_TYPE_OTP_EMAIL");

    /** The contract's {@code SessionId}. */
    private static final Pattern SESSION_ID = Pattern.compile("^[A-Za-z0-9_-]{1,100}$");

    /** The contract's limit of a session list. */
    private static final int MAX_SESSIONS = 100;

    /** The contract's limit of a session's device. */
    private static final int MAX_DEVICE_LENGTH = 500;

    private final IdentityAdminProperties admin;

    private final RestClient restClient;

    ZitadelIdentityProviderAdmin(final IdentityAdminProperties admin, final IdentityProperties identity) {
        this.admin = Objects.requireNonNull(admin, "admin must not be null");
        Objects.requireNonNull(identity, "identity must not be null");
        final SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(admin.timeout());
        requestFactory.setReadTimeout(admin.timeout());
        final URI base = admin.url() != null ? admin.url() : identity.issuer();
        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .baseUrl(base.toString())
                .defaultHeaders(headers -> {
                    if (admin.token() != null) {
                        headers.setBearerAuth(admin.token());
                    }
                })
                .build();
    }

    @Override
    public InviteeAccount prepareInvitee(final String email) {
        Objects.requireNonNull(email, "email must not be null");
        if (!admin.enabled()) {
            return InviteeAccount.SELF_SERVICE;
        }
        try {
            if (exists(email)) {
                return InviteeAccount.EXISTS;
            }
            final String userId;
            try {
                userId = create(email);
            } catch (final HttpClientErrorException.Conflict exception) {
                // Created by a concurrent invitation in the meantime.
                return InviteeAccount.EXISTS;
            }
            invite(userId);
            LOG.info("Created the identity provider account {} for an invitation", userId);
            return InviteeAccount.CREATED;
        } catch (final RestClientException exception) {
            throw new IdentityProviderUnavailableException(
                    "The identity provider could not prepare the invited person's account.", exception);
        }
    }

    @Override
    public SecondFactor secondFactor(final String subject) {
        Objects.requireNonNull(subject, "subject must not be null");
        if (!admin.enabled()) {
            return SecondFactor.UNKNOWN;
        }
        final Map<String, Object> methods;
        try {
            methods = get("/v2/users/{userId}/authentication_methods", subject);
        } catch (final HttpClientErrorException.NotFound exception) {
            return SecondFactor.MISSING;
        } catch (final RestClientException exception) {
            throw new IdentityProviderUnavailableException(
                    "The identity provider could not tell whether the user has a second factor.", exception);
        }
        return methods.get("authMethodTypes") instanceof List<?> types
                && types.stream().anyMatch(SECOND_FACTORS::contains) ? SecondFactor.SET_UP : SecondFactor.MISSING;
    }

    @Override
    public boolean managesSessions() {
        return admin.enabled();
    }

    @Override
    public List<IdentitySession> sessions(final String subject) {
        Objects.requireNonNull(subject, "subject must not be null");
        requireAdmin();
        final Map<String, Object> found;
        try {
            found = post("/v2/sessions/search", Map.of(
                    "query", Map.of("limit", MAX_SESSIONS),
                    "queries", List.of(Map.of("userIdQuery", Map.of("id", subject)))));
        } catch (final RestClientException exception) {
            throw new IdentityProviderUnavailableException("The identity provider could not list the sessions.",
                    exception);
        }
        if (!(found.get("sessions") instanceof List<?> sessions)) {
            return List.of();
        }
        final List<IdentitySession> result = new ArrayList<>();
        for (final Object session : sessions) {
            if (session instanceof Map<?, ?> fields) {
                session(fields).ifPresent(result::add);
            }
        }
        result.sort(Comparator.comparing(IdentitySession::lastUsedAt).reversed());
        return List.copyOf(result);
    }

    @Override
    public void endSession(final String sessionId) {
        Objects.requireNonNull(sessionId, "sessionId must not be null");
        requireAdmin();
        try {
            restClient.method(HttpMethod.DELETE)
                    .uri("/v2/sessions/{sessionId}", sessionId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(Map.of())
                    .retrieve()
                    .toBodilessEntity();
        } catch (final HttpClientErrorException.NotFound exception) {
            LOG.debug("The session to end was gone already");
        } catch (final RestClientException exception) {
            throw new IdentityProviderUnavailableException("The identity provider could not end the session.",
                    exception);
        }
    }

    private void requireAdmin() {
        if (!admin.enabled()) {
            throw new IdentityProviderUnavailableException("No admin access to the identity provider is configured.");
        }
    }

    /** A session of {@code ListSessions}; one without an ID or dates is skipped. */
    private static Optional<IdentitySession> session(final Map<?, ?> fields) {
        if (!(fields.get("id") instanceof String id) || !SESSION_ID.matcher(id).matches()) {
            return Optional.empty();
        }
        final Instant created = instant(fields.get("creationDate"));
        if (created == null) {
            return Optional.empty();
        }
        final Instant changed = instant(fields.get("changeDate"));
        return Optional.of(new IdentitySession(id, device(fields.get("userAgent")), created,
                changed == null ? created : changed));
    }

    /** The user agent's description, or else its {@code User-Agent} header, at most 500 characters. */
    static @Nullable String device(final @Nullable Object userAgent) {
        if (!(userAgent instanceof Map<?, ?> agent)) {
            return null;
        }
        String device = agent.get("description") instanceof String description && !description.isBlank()
                ? description : null;
        if (device == null && agent.get("header") instanceof Map<?, ?> headers) {
            for (final Map.Entry<?, ?> header : headers.entrySet()) {
                if (header.getKey() instanceof String name && name.equalsIgnoreCase("user-agent")
                        && header.getValue() instanceof Map<?, ?> value
                        && value.get("values") instanceof List<?> values && !values.isEmpty()
                        && values.getFirst() instanceof String first && !first.isBlank()) {
                    device = first;
                }
            }
        }
        if (device == null) {
            return null;
        }
        final String stripped = device.strip();
        return stripped.length() > MAX_DEVICE_LENGTH ? stripped.substring(0, MAX_DEVICE_LENGTH) : stripped;
    }

    private static @Nullable Instant instant(final @Nullable Object value) {
        if (!(value instanceof String text)) {
            return null;
        }
        try {
            return OffsetDateTime.parse(text).toInstant();
        } catch (final DateTimeParseException exception) {
            return null;
        }
    }

    /** {@code ListUsers} with an email query, ignoring case. */
    private boolean exists(final String email) {
        final Map<String, Object> found = post("/v2/users", Map.of(
                "query", Map.of("limit", 1),
                "queries", List.of(Map.of("emailQuery", Map.of(
                        "emailAddress", email,
                        "method", "TEXT_QUERY_METHOD_EQUALS_IGNORE_CASE")))));
        return found.get("result") instanceof List<?> result && !result.isEmpty();
    }

    /**
     * {@code CreateUser}: a human user named after the address's local part, which the person can change; the
     * verification code is returned instead of emailed, because the invite code verifies the address.
     */
    private String create(final String email) {
        final String name = localPart(email);
        final Map<String, Object> created = post("/v2/users/new", Map.of(
                "organizationId", Objects.requireNonNull(admin.organizationId()),
                "username", email,
                "human", Map.of(
                        "profile", Map.of("givenName", name, "familyName", name),
                        "email", Map.of("email", email, "returnCode", Map.of()))));
        if (!(created.get("id") instanceof String id) || id.isBlank()) {
            throw new RestClientException("The identity provider returned no user ID");
        }
        return id;
    }

    /** {@code CreateInviteCode}: Zitadel emails the code, with the configured link or its own login page. */
    private void invite(final String userId) {
        final Map<String, Object> body = admin.inviteUrlTemplate() == null ? Map.of()
                : Map.of("sendCode", Map.of("urlTemplate", admin.inviteUrlTemplate(),
                        "applicationName", APPLICATION_NAME));
        post("/v2/users/{userId}/invite_code", body, userId);
    }

    private Map<String, Object> get(final String path, final Object... variables) {
        final Map<String, Object> response = restClient.get()
                .uri(path, variables)
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(JSON_OBJECT);
        return response == null ? Map.of() : response;
    }

    private Map<String, Object> post(final String path, final Map<String, Object> body,
            final @Nullable Object... variables) {
        final Map<String, Object> response = restClient.post()
                .uri(path, variables)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(JSON_OBJECT);
        return response == null ? Map.of() : response;
    }

    /** The part before {@code @}, at most 200 characters (Zitadel's limit for names). */
    static String localPart(final String email) {
        final int at = email.indexOf('@');
        final String local = (at <= 0 ? email : email.substring(0, at)).toLowerCase(Locale.ROOT);
        return local.length() > 200 ? local.substring(0, 200) : local;
    }
}

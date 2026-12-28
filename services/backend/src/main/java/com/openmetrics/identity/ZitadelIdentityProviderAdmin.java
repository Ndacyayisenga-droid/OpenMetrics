package com.openmetrics.identity;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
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
 */
@Service
class ZitadelIdentityProviderAdmin implements IdentityProviderAdmin {

    private static final Logger LOG = LoggerFactory.getLogger(ZitadelIdentityProviderAdmin.class);

    /** The application name in Zitadel's invite email. */
    private static final String APPLICATION_NAME = "Open Metrics";

    private static final ParameterizedTypeReference<Map<String, Object>> JSON_OBJECT =
            new ParameterizedTypeReference<>() { };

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

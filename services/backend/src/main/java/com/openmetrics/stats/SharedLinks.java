package com.openmetrics.stats;

import com.openmetrics.FieldError;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.api.model.SharedLinkInput;
import com.openmetrics.api.model.SharedSection;
import com.openmetrics.audit.Actor;
import com.openmetrics.audit.AuditLog;
import com.openmetrics.audit.Target;
import com.openmetrics.plans.Entitlements;
import com.openmetrics.plans.Feature;
import com.openmetrics.sites.SiteAccess;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import com.openmetrics.stats.SharedLinkRepository.OpenLink;
import com.openmetrics.stats.SharedLinkRepository.StoredLink;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Shared dashboard links (feature A19; contracts/openapi.yaml, Sharing and Shared dashboards tags). Owners and admins
 * create, list and revoke a site's links. Anyone with a link's token reads the views it shares, and nothing else:
 * the token names the link, the link names its site and views. Only the token's SHA-256 hash is stored, and the
 * optional password only as a PBKDF2 hash. A correct password answers with a grant, an HMAC keyed with the password's
 * hash, so the password is sent once and a new password or revoking the link ends every grant.
 */
@Service
@OnlyInRoles(Role.APP)
class SharedLinks {

    /**
     * {@code SharedLinkList.data}'s limit (contracts/openapi.yaml): no plan allows a site more links
     * ({@link Feature#SHARED_LINKS}).
     */
    static final int MAX_LINKS = 50;

    /** A link expires at most this far ahead. */
    static final Duration MAX_LIFETIME = Duration.ofDays(366);

    private static final String NOT_FOUND = "No shared link with this ID.";

    private static final String LINK_NOT_FOUND = "The link is unknown, was revoked or has expired.";

    private static final String HMAC = "HmacSHA256";

    private static final PasswordEncoder PASSWORDS = Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();

    private final SiteAccess siteAccess;

    private final SharedLinkRepository links;

    private final SharedLinkRateLimiter limiter;

    private final AuditLog auditLog;

    private final SharingProperties properties;

    private final Clock clock;

    private final Entitlements entitlements;

    @Autowired
    SharedLinks(final SiteAccess siteAccess, final SharedLinkRepository links, final SharedLinkRateLimiter limiter,
            final AuditLog auditLog, final SharingProperties properties, final Entitlements entitlements) {
        this(siteAccess, links, limiter, auditLog, properties, entitlements, Clock.systemUTC());
    }

    SharedLinks(final SiteAccess siteAccess, final SharedLinkRepository links, final SharedLinkRateLimiter limiter,
            final AuditLog auditLog, final SharingProperties properties, final Entitlements entitlements,
            final Clock clock) {
        this.entitlements = Objects.requireNonNull(entitlements, "entitlements must not be null");
        this.siteAccess = Objects.requireNonNull(siteAccess, "siteAccess must not be null");
        this.links = Objects.requireNonNull(links, "links must not be null");
        this.limiter = Objects.requireNonNull(limiter, "limiter must not be null");
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * A link created, with its token, which is not stored.
     *
     * @param link the link
     * @param token its token
     */
    record Created(StoredLink link, String token) {

        /** Does not show the token. */
        @Override
        public String toString() {
            return "Created[link=" + link + "]";
        }
    }

    /**
     * A link opened for its numbers.
     *
     * @param link the link
     * @param site its site, readable for the link's views only
     * @param siteName its site's name
     * @param grant what to send instead of the password, or {@code null} for a link without one
     * @param grantExpiresAt when the grant stops working, or {@code null}
     */
    record Opened(StoredLink link, ReadableSite site, String siteName, @Nullable String grant,
            @Nullable Instant grantExpiresAt) {

        /** Does not show the grant. */
        @Override
        public String toString() {
            return "Opened[link=" + link + ", siteName=" + siteName + "]";
        }
    }

    /** The site's links; for owners and admins. */
    List<StoredLink> list(final UUID userId, final UUID siteId) {
        manageable(userId, siteId);
        return links.list(siteId);
    }

    @Transactional
    Created create(final UUID userId, final UUID siteId, final SharedLinkInput input) {
        final ReadableSite site = manageable(userId, siteId);
        final Instant now = clock.instant();
        final List<FieldError> errors = new ArrayList<>();
        final String name = input.name().strip();
        if (name.isEmpty()) {
            errors.add(new FieldError("/name", "required", "Enter a name of 1 to 60 characters."));
        }
        final @Nullable Instant expiresAt = input.expiresAt() == null ? null : input.expiresAt().toInstant();
        if (expiresAt != null && (!expiresAt.isAfter(now) || expiresAt.isAfter(now.plus(MAX_LIFETIME)))) {
            errors.add(new FieldError("/expires_at", "out_of_range",
                    "expires_at must be in the future and at most one year ahead."));
        }
        if (!errors.isEmpty()) {
            throw new ValidationFailedException(errors.toArray(FieldError[]::new));
        }
        links.lock(siteId);
        final long limit = entitlements.allowance(site.organizationId(), Feature.SHARED_LINKS).limit(MAX_LINKS);
        if (links.count(siteId) >= limit) {
            throw new SharedLinkConflictException(limit == 0 ? "Your plan does not include shared links."
                    : "Your plan allows a site at most " + limit + " shared links. Revoke one to add another.");
        }
        final String token = ReportSchedules.token();
        final List<String> sections = Arrays.stream(SharedSection.values())
                .filter(input.sections()::contains).map(SharedSection::getValue).toList();
        final @Nullable String password = input.password();
        final UUID id = links.create(siteId, name, ReportSchedules.hash(token), sections,
                password == null ? null : PASSWORDS.encode(password), expiresAt, userId);
        auditLog.record(Actor.user(userId), "shared_link.created", Target.of(site.organizationId(), "site", siteId),
                Map.of("shared_link_id", id.toString(), "sections", String.join(",", sections),
                        "password_protected", Boolean.toString(password != null)));
        return new Created(links.find(siteId, id).orElseThrow(() -> new SharedLinkNotFoundException(NOT_FOUND)),
                token);
    }

    @Transactional
    void revoke(final UUID userId, final UUID siteId, final UUID linkId) {
        final ReadableSite site = manageable(userId, siteId);
        if (!links.delete(siteId, linkId)) {
            throw new SharedLinkNotFoundException(NOT_FOUND);
        }
        auditLog.record(Actor.user(userId), "shared_link.revoked", Target.of(site.organizationId(), "site", siteId),
                Map.of("shared_link_id", linkId.toString()));
    }

    /**
     * Finds the link of a token, counted as a read of the link.
     *
     * @throws SharedLinkNotFoundException for an unknown, revoked or expired token
     * @throws SharedLinkRateLimitedException over the link's limit
     */
    OpenLink describe(final String token) {
        final OpenLink open = links.open(ReportSchedules.hash(token), clock.instant())
                .orElseThrow(() -> new SharedLinkNotFoundException(LINK_NOT_FOUND));
        limiter.hit(open.link().id(), SharedLinkRateLimiter.Kind.VIEW);
        return open;
    }

    /**
     * Opens a link for its numbers: with its password or a grant if it has a password.
     *
     * @param token the link's token
     * @param password the password, or {@code null}
     * @param grant a grant of an earlier answer, or {@code null}
     * @return the link and its site
     * @throws SharedLinkNotFoundException for an unknown, revoked or expired token
     * @throws SharedLinkLockedException for a link with a password, without a correct password or working grant
     * @throws SharedLinkRateLimitedException over the link's limits
     */
    @Transactional
    Opened open(final String token, final @Nullable String password, final @Nullable String grant) {
        final Instant now = clock.instant();
        final OpenLink open = describe(token);
        final StoredLink link = open.link();
        @Nullable String answer = null;
        @Nullable Instant answerExpires = null;
        final @Nullable String passwordHash = link.passwordHash();
        if (passwordHash != null) {
            final @Nullable Instant granted = grant == null ? null : grantExpiry(link.id(), passwordHash, grant, now);
            if (granted != null) {
                answer = grant;
                answerExpires = granted;
            } else if (password != null && !password.isEmpty()) {
                limiter.hit(link.id(), SharedLinkRateLimiter.Kind.PASSWORD);
                if (!PASSWORDS.matches(password, passwordHash)) {
                    throw new SharedLinkLockedException("The password is wrong.");
                }
                answerExpires = now.plus(properties.grantValidity());
                answer = grant(link.id(), passwordHash, answerExpires);
            } else {
                throw new SharedLinkLockedException(grant == null ? "This link needs its password."
                        : "The grant no longer works. Enter the password again.");
            }
        }
        links.viewed(link.id(), now);
        return new Opened(link, siteAccess.readableInOrganization(open.organizationId(), link.siteId()),
                open.siteName(), answer, answerExpires);
    }

    /** A grant: the expiry in epoch seconds and an HMAC of the link and expiry, keyed with the password's hash. */
    static String grant(final UUID linkId, final String passwordHash, final Instant expiresAt) {
        final long seconds = expiresAt.getEpochSecond();
        return seconds + "." + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(mac(passwordHash, linkId + ":" + seconds));
    }

    /** The expiry of a grant that works for the link and its password at {@code now}, or {@code null}. */
    static @Nullable Instant grantExpiry(final UUID linkId, final String passwordHash, final String grant,
            final Instant now) {
        final int dot = grant.indexOf('.');
        if (dot < 1) {
            return null;
        }
        final long seconds;
        final byte[] given;
        try {
            seconds = Long.parseLong(grant.substring(0, dot));
            given = Base64.getUrlDecoder().decode(grant.substring(dot + 1));
        } catch (final IllegalArgumentException exception) {
            return null;
        }
        final Instant expiresAt = Instant.ofEpochSecond(seconds);
        if (!expiresAt.isAfter(now)
                || !MessageDigest.isEqual(given, mac(passwordHash, linkId + ":" + seconds))) {
            return null;
        }
        return expiresAt;
    }

    private static byte[] mac(final String passwordHash, final String message) {
        try {
            final Mac mac = Mac.getInstance(HMAC);
            mac.init(new SecretKeySpec(ReportSchedules.hash("grant:" + passwordHash), HMAC));
            return mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
        } catch (final GeneralSecurityException exception) {
            throw new IllegalStateException("HMAC-SHA-256 is not available", exception);
        }
    }

    private ReadableSite manageable(final UUID userId, final UUID siteId) {
        final ReadableSite site = siteAccess.readable(userId, siteId);
        if (!siteAccess.manageable(userId, siteId)) {
            throw new SharedLinkForbiddenException("Only owners and admins share dashboards.");
        }
        return site;
    }
}

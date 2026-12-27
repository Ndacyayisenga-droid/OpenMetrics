package com.openmetrics.stats;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.api.SharingApi;
import com.openmetrics.api.model.SharedLink;
import com.openmetrics.api.model.SharedLinkCreated;
import com.openmetrics.api.model.SharedLinkInput;
import com.openmetrics.api.model.SharedLinkList;
import com.openmetrics.api.model.SharedSection;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.stats.SharedLinkRepository.StoredLink;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Sharing endpoints of the contract ({@link SharingApi}): owners and admins create, list and revoke a site's
 * shared dashboard links ({@link SharedLinks}). The {@code Idempotency-Key} header is handled before the request gets
 * here.
 */
@RestController
@OnlyInRoles(Role.APP)
class SharingController implements SharingApi {

    private final UserProfiles userProfiles;

    private final SharedLinks links;

    SharingController(final UserProfiles userProfiles, final SharedLinks links) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.links = Objects.requireNonNull(links, "links must not be null");
    }

    @Override
    public ResponseEntity<SharedLinkList> listSharedLinks(final UUID siteId) {
        return ResponseEntity.ok(new SharedLinkList(links.list(userProfiles.current().id(), siteId).stream()
                .map(SharingController::link).toList()));
    }

    @Override
    public ResponseEntity<SharedLinkCreated> createSharedLink(final UUID siteId, final SharedLinkInput sharedLinkInput,
            final @Nullable String idempotencyKey) {
        final SharedLinks.Created created = links.create(userProfiles.current().id(), siteId, sharedLinkInput);
        return ResponseEntity.status(HttpStatus.CREATED).body(new SharedLinkCreated(link(created.link()),
                created.token()));
    }

    @Override
    public ResponseEntity<Void> revokeSharedLink(final UUID siteId, final UUID sharedLinkId,
            final @Nullable String idempotencyKey) {
        links.revoke(userProfiles.current().id(), siteId, sharedLinkId);
        return ResponseEntity.noContent().build();
    }

    /** The views of a stored link, in the contract's order. */
    static Set<SharedSection> sections(final StoredLink link) {
        final Set<SharedSection> sections = new LinkedHashSet<>();
        for (final String section : link.sections()) {
            sections.add(SharedSection.fromValue(section));
        }
        return sections;
    }

    private static SharedLink link(final StoredLink link) {
        return new SharedLink(link.id(), link.siteId(), link.name(), sections(link), link.passwordHash() != null,
                utc(link.expiresAt()), link.createdAt().atOffset(ZoneOffset.UTC), utc(link.lastViewedAt()));
    }

    private static @Nullable OffsetDateTime utc(final @Nullable Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }
}

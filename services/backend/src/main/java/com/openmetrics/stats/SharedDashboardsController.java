package com.openmetrics.stats;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.api.SharedDashboardsApi;
import com.openmetrics.api.model.SharedDashboard;
import com.openmetrics.api.model.SharedDashboardInfo;
import com.openmetrics.api.model.SharedDashboardRequest;
import com.openmetrics.api.model.SharedDashboardToken;
import com.openmetrics.api.model.SharedRange;
import com.openmetrics.stats.SharedLinkRepository.OpenLink;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * What a shared dashboard link shows ({@link SharedDashboardsApi}). These operations need no sign-in (paths under
 * {@code /api/v1/public/}, opened by the identity module): the token is the authorization, and it reads only its
 * link's site and views ({@link SharedLinks}, {@link StatsController#shared}).
 */
@RestController
@OnlyInRoles(Role.APP)
class SharedDashboardsController implements SharedDashboardsApi {

    private final SharedLinks links;

    private final StatsController stats;

    SharedDashboardsController(final SharedLinks links, final StatsController stats) {
        this.links = Objects.requireNonNull(links, "links must not be null");
        this.stats = Objects.requireNonNull(stats, "stats must not be null");
    }

    @Override
    public ResponseEntity<SharedDashboardInfo> describeSharedDashboard(
            final SharedDashboardToken sharedDashboardToken) {
        final OpenLink open = links.describe(sharedDashboardToken.token());
        final @Nullable Instant expiresAt = open.link().expiresAt();
        return ResponseEntity.ok(new SharedDashboardInfo(open.siteName(), SharingController.sections(open.link()),
                open.link().passwordHash() != null, expiresAt == null ? null : expiresAt.atOffset(ZoneOffset.UTC)));
    }

    @Override
    public ResponseEntity<SharedDashboard> viewSharedDashboard(final SharedDashboardRequest sharedDashboardRequest) {
        final SharedLinks.Opened opened = links.open(sharedDashboardRequest.token(),
                sharedDashboardRequest.password(), sharedDashboardRequest.grant());
        final @Nullable SharedRange range = sharedDashboardRequest.range();
        return ResponseEntity.ok(stats.shared(opened, range == null ? SharedRange._30D : range));
    }
}

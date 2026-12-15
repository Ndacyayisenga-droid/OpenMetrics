package com.openelements.openmetrics.sites;

import com.openelements.openmetrics.OnlyInRoles;
import com.openelements.openmetrics.Role;
import com.openelements.openmetrics.api.HostnamesApi;
import com.openelements.openmetrics.api.model.Hostname;
import com.openelements.openmetrics.api.model.HostnameCreate;
import com.openelements.openmetrics.api.model.HostnameList;
import com.openelements.openmetrics.identity.UserProfiles;
import com.openelements.openmetrics.sites.SiteRepository.StoredHostname;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Hostnames endpoints of the contract ({@link HostnamesApi}): the hostnames a site's browser events may come
 * from. The {@code Idempotency-Key} header is handled before the request gets here (identity module).
 */
@RestController
@OnlyInRoles(Role.APP)
class HostnamesController implements HostnamesApi {

    private final UserProfiles userProfiles;

    private final SiteService sites;

    HostnamesController(final UserProfiles userProfiles, final SiteService sites) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.sites = Objects.requireNonNull(sites, "sites must not be null");
    }

    @Override
    public ResponseEntity<HostnameList> listHostnames(final UUID siteId) {
        return ResponseEntity.ok(new HostnameList(sites.hostnames(userProfiles.current().id(), siteId).stream()
                .map(HostnamesController::hostname).toList()));
    }

    @Override
    public ResponseEntity<Hostname> addHostname(final UUID siteId, final HostnameCreate hostnameCreate,
            final @Nullable String idempotencyKey) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(hostname(sites.addHostname(userProfiles.current().id(), siteId, hostnameCreate.hostname())));
    }

    @Override
    public ResponseEntity<Void> removeHostname(final UUID siteId, final String hostname,
            final @Nullable String idempotencyKey) {
        sites.removeHostname(userProfiles.current().id(), siteId, hostname);
        return ResponseEntity.noContent().build();
    }

    private static Hostname hostname(final StoredHostname hostname) {
        return new Hostname(hostname.hostname(), hostname.createdAt().atOffset(ZoneOffset.UTC));
    }
}

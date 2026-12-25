package com.openmetrics.explorer;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.sites.SiteAccess;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Authorizes the Explorer's requests: the site must be one the user may read and the environment one it has, else
 * {@code 404}, like a site that does not exist.
 */
@Component
@OnlyInRoles(Role.APP)
class ExplorerSites {

    /** The environment when the request names none. */
    static final String DEFAULT_ENVIRONMENT = "production";

    private final UserProfiles userProfiles;

    private final SiteAccess siteAccess;

    ExplorerSites(final UserProfiles userProfiles, final SiteAccess siteAccess) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.siteAccess = Objects.requireNonNull(siteAccess, "siteAccess must not be null");
    }

    /**
     * Returns the user, the site and the environment of a request.
     *
     * @param siteId the site
     * @param environment the environment the request names, or {@code null} for production
     * @return what the request reads
     * @throws EnvironmentNotFoundException if the site has no such environment
     */
    Watched resolve(final UUID siteId, final @Nullable String environment) {
        final UUID userId = userProfiles.current().id();
        final ReadableSite site = siteAccess.readable(userId, siteId);
        final String name = environment == null ? DEFAULT_ENVIRONMENT : environment;
        if (!DEFAULT_ENVIRONMENT.equals(name) && !siteAccess.hasEnvironment(site, name)) {
            throw new EnvironmentNotFoundException();
        }
        return new Watched(userId, site.siteId(), name);
    }

    /**
     * The user, site and environment of a request.
     *
     * @param userId the user
     * @param siteId the site
     * @param environment the environment
     */
    record Watched(UUID userId, UUID siteId, String environment) {
    }

    /** The request names an environment the site does not have. */
    static final class EnvironmentNotFoundException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        EnvironmentNotFoundException() {
            super("The site has no environment with this name.");
        }
    }
}

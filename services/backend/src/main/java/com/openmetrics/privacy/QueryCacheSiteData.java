package com.openmetrics.privacy;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * The in-process caches that can hold a site's data: stats results (10 seconds, StatsController) and tracking keys
 * in ingest (1 minute). They live in other processes, so the worker cannot clear them, and need not: a deleted site
 * is never served from them (every stats request checks access first, and its keys stopped working with the
 * request), and nothing new is cached for it after the request. The task is verified once the longest cache
 * lifetime has passed since the request, when every entry has expired; until then it is not {@link #settled settled}.
 */
@Component
@OnlyInRoles(Role.WORKER)
class QueryCacheSiteData implements SiteDataStore {

    /** The longest lifetime of a cache entry that can hold site data. */
    static final Duration LONGEST_LIFETIME = Duration.ofMinutes(1);

    private final Clock clock;

    QueryCacheSiteData(final Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public String name() {
        return "query_cache";
    }

    @Override
    public void delete(final List<DeletionRequest> requests) {
        // Nothing to delete: the entries expire on their own.
    }

    @Override
    public boolean settled(final DeletionRequest request) {
        return !holdsData(request);
    }

    @Override
    public boolean holdsData(final DeletionRequest request) {
        return request.requestedAt().plus(LONGEST_LIFETIME).isAfter(clock.instant());
    }
}

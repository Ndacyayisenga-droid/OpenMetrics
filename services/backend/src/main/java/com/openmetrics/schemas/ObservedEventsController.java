package com.openmetrics.schemas;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.api.ObservedEventsApi;
import com.openmetrics.api.model.ObservedEvent;
import com.openmetrics.api.model.ObservedEventList;
import com.openmetrics.api.model.ObservedEventSummary;
import com.openmetrics.api.model.ObservedProperty;
import com.openmetrics.api.model.ObservedPropertyType;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.sites.SiteAccess;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Observed events endpoints of the contract ({@link ObservedEventsApi}): the event names a site sent and the
 * properties seen with each, from the observed-properties catalogue (D12), the basis for creating a schema from the
 * events a site already sends. Every member of the site's organization may read them.
 */
@RestController
@OnlyInRoles(Role.APP)
class ObservedEventsController implements ObservedEventsApi {

    private final UserProfiles userProfiles;

    private final SiteAccess siteAccess;

    private final ObservedEventRepository observed;

    ObservedEventsController(final UserProfiles userProfiles, final SiteAccess siteAccess,
            final ObservedEventRepository observed) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.siteAccess = Objects.requireNonNull(siteAccess, "siteAccess must not be null");
        this.observed = Objects.requireNonNull(observed, "observed must not be null");
    }

    @Override
    public ResponseEntity<ObservedEventList> listObservedEvents(final UUID siteId, final @Nullable String environment) {
        final ReadableSite site = readable(siteId, environment);
        return ResponseEntity.ok(new ObservedEventList(observed.names(site.siteId(), environment).stream()
                .map(name -> new ObservedEventSummary(name.eventName(), time(name.firstSeenAt()),
                        time(name.lastSeenAt()), name.propertyCount()))
                .toList()));
    }

    @Override
    public ResponseEntity<ObservedEvent> getObservedEvent(final UUID siteId, final String eventName,
            final @Nullable String environment) {
        final ReadableSite site = readable(siteId, environment);
        final ObservedEventRepository.Observed event = observed.event(site.siteId(), environment, eventName)
                .orElseThrow(() -> new EventSchemaNotFoundException("The site never sent an event with this name."));
        return ResponseEntity.ok(new ObservedEvent(eventName, time(event.name().firstSeenAt()),
                time(event.name().lastSeenAt()), event.properties().stream()
                        .map(property -> new ObservedProperty(property.path(),
                                property.types().stream().map(ObservedPropertyType::fromValue).toList(),
                                time(property.firstSeenAt()), time(property.lastSeenAt())))
                        .toList()));
    }

    /** The site, if the user may read it and it has the environment; else {@code 404}. */
    private ReadableSite readable(final UUID siteId, final @Nullable String environment) {
        final ReadableSite site = siteAccess.readable(userProfiles.current().id(), siteId);
        if (environment != null && !siteAccess.hasEnvironment(site, environment)) {
            throw new EventSchemaNotFoundException("The site has no environment with this name.");
        }
        return site;
    }

    private static OffsetDateTime time(final Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}

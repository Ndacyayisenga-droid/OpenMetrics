package com.openmetrics.stats;

import com.openmetrics.FieldError;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.audit.Actor;
import com.openmetrics.audit.AuditLog;
import com.openmetrics.audit.Target;
import com.openmetrics.sites.SiteAccess;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import com.openmetrics.stats.FunnelRepository.Definition;
import com.openmetrics.stats.FunnelRepository.Step;
import com.openmetrics.stats.FunnelRepository.StepType;
import com.openmetrics.stats.FunnelRepository.StoredFunnel;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Funnels (contracts/openapi.yaml, Funnels tag): steps a visit goes through in order. Every member lists them; owners
 * and admins create, change and delete them. The visits at each step are computed from the events when asked for
 * ({@code stats/funnels/{funnel_id}}), so changed steps apply to past numbers too.
 */
@Service
@OnlyInRoles(Role.APP)
class Funnels {

    /** A site has at most this many funnels (contracts/openapi.yaml, {@code FunnelList.data}). */
    static final int MAX_FUNNELS = 20;

    /** A funnel has at least this many steps (contracts/openapi.yaml, {@code FunnelInput.steps}). */
    static final int MIN_STEPS = 2;

    /** A funnel has at most this many steps (contracts/openapi.yaml, {@code FunnelInput.steps}). */
    static final int MAX_STEPS = 8;

    /** A name has at most this many characters (contracts/openapi.yaml, {@code FunnelName}). */
    static final int MAX_NAME_LENGTH = 60;

    private static final String NOT_FOUND = "No funnel with this ID.";

    private static final String DUPLICATE = "The site already has a funnel with this name.";

    private final SiteAccess siteAccess;

    private final FunnelRepository funnels;

    private final AuditLog auditLog;

    Funnels(final SiteAccess siteAccess, final FunnelRepository funnels, final AuditLog auditLog) {
        this.siteAccess = Objects.requireNonNull(siteAccess, "siteAccess must not be null");
        this.funnels = Objects.requireNonNull(funnels, "funnels must not be null");
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog must not be null");
    }

    /** The funnels of a site the user can read, sorted by name regardless of case. */
    List<StoredFunnel> list(final UUID userId, final UUID siteId) {
        siteAccess.readable(userId, siteId);
        return funnels.list(siteId);
    }

    @Transactional
    StoredFunnel create(final UUID userId, final UUID siteId, final Input input) {
        final ReadableSite site = manageable(userId, siteId);
        final Definition definition = definition(input);
        funnels.lock(siteId);
        if (funnels.count(siteId) >= MAX_FUNNELS) {
            throw new FunnelConflictException("A site has at most " + MAX_FUNNELS
                    + " funnels. Delete one to add another.");
        }
        final StoredFunnel created;
        try {
            created = funnels.create(siteId, definition, userId);
        } catch (final DuplicateKeyException exception) {
            throw new FunnelConflictException(DUPLICATE);
        }
        record(userId, site, "funnel.created", created.id());
        return created;
    }

    @Transactional
    StoredFunnel update(final UUID userId, final UUID siteId, final UUID funnelId, final Input input) {
        final ReadableSite site = manageable(userId, siteId);
        final Definition definition = definition(input);
        final StoredFunnel updated;
        try {
            updated = funnels.update(siteId, funnelId, definition)
                    .orElseThrow(() -> new FunnelNotFoundException(NOT_FOUND));
        } catch (final DuplicateKeyException exception) {
            throw new FunnelConflictException(DUPLICATE);
        }
        record(userId, site, "funnel.updated", funnelId);
        return updated;
    }

    @Transactional
    void delete(final UUID userId, final UUID siteId, final UUID funnelId) {
        final ReadableSite site = manageable(userId, siteId);
        if (!funnels.delete(siteId, funnelId)) {
            throw new FunnelNotFoundException(NOT_FOUND);
        }
        record(userId, site, "funnel.deleted", funnelId);
    }

    private ReadableSite manageable(final UUID userId, final UUID siteId) {
        final ReadableSite site = siteAccess.readable(userId, siteId);
        if (!siteAccess.manageable(userId, siteId)) {
            throw new FunnelForbiddenException("Only owners and admins can change funnels.");
        }
        return site;
    }

    private void record(final UUID userId, final ReadableSite site, final String action, final UUID funnelId) {
        auditLog.record(Actor.user(userId), action, Target.of(site.organizationId(), "site", site.siteId()),
                Map.of("funnel_id", funnelId.toString()));
    }

    /** Checks a funnel as sent and returns its definition. */
    private static Definition definition(final Input input) {
        final String name = input.name().strip();
        if (name.isEmpty() || name.length() > MAX_NAME_LENGTH) {
            throw invalid("/name", FieldError.INVALID_FORMAT,
                    "A funnel name has 1 to " + MAX_NAME_LENGTH + " characters, not only spaces.");
        }
        if (input.steps().size() < MIN_STEPS || input.steps().size() > MAX_STEPS) {
            throw invalid("/steps", "out_of_range", "A funnel has " + MIN_STEPS + " to " + MAX_STEPS + " steps.");
        }
        final List<Step> steps = new ArrayList<>();
        for (int i = 0; i < input.steps().size(); i++) {
            steps.add(step("/steps/" + i, input.steps().get(i)));
        }
        return new Definition(name, steps);
    }

    private static Step step(final String pointer, final StepInput input) {
        if (input.type() == StepType.PAGEVIEW) {
            if (input.eventName() != null) {
                throw invalid(pointer + "/event_name", "out_of_range", "A pageview step has a path, not an event name.");
            }
            final String path = input.path();
            if (path == null) {
                throw invalid(pointer + "/path", "required", "A pageview step needs a path.");
            }
            if (path.length() > Goals.MAX_PATH_LENGTH || !Goals.PATH.matcher(path).matches()) {
                throw invalid(pointer + "/path", FieldError.INVALID_FORMAT, "A path starts with / and has at most "
                        + Goals.MAX_PATH_LENGTH + " characters, without spaces; * matches any characters.");
            }
            return new Step(StepType.PAGEVIEW, path, null);
        }
        if (input.path() != null) {
            throw invalid(pointer + "/path", "out_of_range", "An event step has an event name, not a path.");
        }
        final String eventName = input.eventName();
        if (eventName == null) {
            throw invalid(pointer + "/event_name", "required", "An event step needs an event name.");
        }
        if (!Goals.EVENT_NAME.matcher(eventName).matches() || "pageview".equals(eventName)) {
            throw invalid(pointer + "/event_name", FieldError.INVALID_FORMAT, "An event name has 1 to 120 characters"
                    + " from A–Z, a–z, 0–9 and _ . : -, and is not pageview: use a pageview step for pages.");
        }
        return new Step(StepType.EVENT, null, eventName);
    }

    private static ValidationFailedException invalid(final String pointer, final String code, final String detail) {
        return new ValidationFailedException(new FieldError(pointer, code, detail));
    }

    /**
     * A funnel as sent, not yet checked.
     *
     * @param name the name
     * @param steps the steps in order
     */
    record Input(String name, List<StepInput> steps) {

        /** Copies the steps and checks that the required values are not null. */
        Input {
            Objects.requireNonNull(name, "name must not be null");
            steps = List.copyOf(steps);
        }
    }

    /**
     * A step as sent, not yet checked.
     *
     * @param type what completes the step
     * @param path the page of a pageview step
     * @param eventName the custom event of an event step
     */
    record StepInput(StepType type, @Nullable String path, @Nullable String eventName) {

        /** Checks that the type is not null. */
        StepInput {
            Objects.requireNonNull(type, "type must not be null");
        }
    }
}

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
import com.openmetrics.stats.GoalRepository.CountBy;
import com.openmetrics.stats.GoalRepository.Definition;
import com.openmetrics.stats.GoalRepository.StoredGoal;
import com.openmetrics.stats.GoalRepository.Type;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Goals (contracts/openapi.yaml, Goals tag): what counts as a conversion on a site. Every member lists them; owners
 * and admins create, change and delete them. Conversions are computed from the events when asked for
 * ({@code stats/conversions}), so a changed goal applies to past numbers too.
 */
@Service
@OnlyInRoles(Role.APP)
class Goals {

    /** A site has at most this many goals (contracts/openapi.yaml, {@code GoalList.data}). */
    static final int MAX_GOALS = 20;

    /** A name has at most this many characters (contracts/openapi.yaml, {@code GoalName}). */
    static final int MAX_NAME_LENGTH = 60;

    /** A path has at most this many characters (contracts/openapi.yaml, {@code GoalPath}). */
    static final int MAX_PATH_LENGTH = 500;

    /** A path starts with {@code /} and has no white space (contracts/openapi.yaml, {@code GoalPath}). */
    private static final Pattern PATH = Pattern.compile("/\\S*");

    /** An event name as the tracking protocol allows it (contracts/openapi.yaml, {@code GoalEventName}). */
    private static final Pattern EVENT_NAME = Pattern.compile("[A-Za-z0-9_.:-]{1,120}");

    private static final String NOT_FOUND = "No goal with this ID.";

    private static final String DUPLICATE = "The site already has a goal with this name.";

    private final SiteAccess siteAccess;

    private final GoalRepository goals;

    private final AuditLog auditLog;

    Goals(final SiteAccess siteAccess, final GoalRepository goals, final AuditLog auditLog) {
        this.siteAccess = Objects.requireNonNull(siteAccess, "siteAccess must not be null");
        this.goals = Objects.requireNonNull(goals, "goals must not be null");
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog must not be null");
    }

    /** The goals of a site the user can read, sorted by name regardless of case. */
    List<StoredGoal> list(final UUID userId, final UUID siteId) {
        siteAccess.readable(userId, siteId);
        return goals.list(siteId);
    }

    @Transactional
    StoredGoal create(final UUID userId, final UUID siteId, final Input input) {
        final ReadableSite site = manageable(userId, siteId);
        final Definition definition = definition(input);
        goals.lock(siteId);
        if (goals.count(siteId) >= MAX_GOALS) {
            throw new GoalConflictException("A site has at most " + MAX_GOALS + " goals. Delete one to add another.");
        }
        final StoredGoal created;
        try {
            created = goals.create(siteId, definition, userId);
        } catch (final DuplicateKeyException exception) {
            throw new GoalConflictException(DUPLICATE);
        }
        record(userId, site, "goal.created", created.id());
        return created;
    }

    @Transactional
    StoredGoal update(final UUID userId, final UUID siteId, final UUID goalId, final Input input) {
        final ReadableSite site = manageable(userId, siteId);
        final Definition definition = definition(input);
        final StoredGoal updated;
        try {
            updated = goals.update(siteId, goalId, definition).orElseThrow(() -> new GoalNotFoundException(NOT_FOUND));
        } catch (final DuplicateKeyException exception) {
            throw new GoalConflictException(DUPLICATE);
        }
        record(userId, site, "goal.updated", goalId);
        return updated;
    }

    @Transactional
    void delete(final UUID userId, final UUID siteId, final UUID goalId) {
        final ReadableSite site = manageable(userId, siteId);
        if (!goals.delete(siteId, goalId)) {
            throw new GoalNotFoundException(NOT_FOUND);
        }
        record(userId, site, "goal.deleted", goalId);
    }

    private ReadableSite manageable(final UUID userId, final UUID siteId) {
        final ReadableSite site = siteAccess.readable(userId, siteId);
        if (!siteAccess.manageable(userId, siteId)) {
            throw new GoalForbiddenException("Only owners and admins can change goals.");
        }
        return site;
    }

    private void record(final UUID userId, final ReadableSite site, final String action, final UUID goalId) {
        auditLog.record(Actor.user(userId), action, Target.of(site.organizationId(), "site", site.siteId()),
                Map.of("goal_id", goalId.toString()));
    }

    /** Checks a goal as sent and returns its definition. */
    private static Definition definition(final Input input) {
        final String name = input.name().strip();
        if (name.isEmpty() || name.length() > MAX_NAME_LENGTH) {
            throw invalid("/name", FieldError.INVALID_FORMAT,
                    "A goal name has 1 to " + MAX_NAME_LENGTH + " characters, not only spaces.");
        }
        if (input.type() == Type.PAGEVIEW) {
            if (input.eventName() != null) {
                throw invalid("/event_name", "out_of_range", "A pageview goal has a path, not an event name.");
            }
            final String path = input.path();
            if (path == null) {
                throw invalid("/path", "required", "A pageview goal needs a path.");
            }
            if (path.length() > MAX_PATH_LENGTH || !PATH.matcher(path).matches()) {
                throw invalid("/path", FieldError.INVALID_FORMAT, "A path starts with / and has at most "
                        + MAX_PATH_LENGTH + " characters, without spaces; * matches any characters.");
            }
            return new Definition(name, Type.PAGEVIEW, path, null, input.countBy());
        }
        if (input.path() != null) {
            throw invalid("/path", "out_of_range", "An event or revenue goal has an event name, not a path.");
        }
        final String eventName = input.eventName();
        if (eventName == null) {
            throw invalid("/event_name", "required", "An event or revenue goal needs an event name.");
        }
        if (!EVENT_NAME.matcher(eventName).matches() || "pageview".equals(eventName)) {
            throw invalid("/event_name", FieldError.INVALID_FORMAT, "An event name has 1 to 120 characters from"
                    + " A–Z, a–z, 0–9 and _ . : -, and is not pageview: use a pageview goal for pages.");
        }
        return new Definition(name, input.type(), null, eventName, input.countBy());
    }

    private static ValidationFailedException invalid(final String pointer, final String code, final String detail) {
        return new ValidationFailedException(new FieldError(pointer, code, detail));
    }

    /**
     * A goal as sent, not yet checked.
     *
     * @param name the name
     * @param type what completes the goal
     * @param path the page of a pageview goal
     * @param eventName the custom event of an event or revenue goal
     * @param countBy what a conversion is
     */
    record Input(String name, Type type, @Nullable String path, @Nullable String eventName, CountBy countBy) {

        /** Checks that the required values are not null. */
        Input {
            Objects.requireNonNull(name, "name must not be null");
            Objects.requireNonNull(type, "type must not be null");
            Objects.requireNonNull(countBy, "countBy must not be null");
        }
    }
}

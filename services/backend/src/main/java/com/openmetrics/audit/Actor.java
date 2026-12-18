package com.openmetrics.audit;

import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Who took an audited action: a user, a staff member, or the system (a scheduled task).
 *
 * @param type the kind of actor
 * @param id the user or staff member; {@code null} exactly for the system
 */
public record Actor(Type type, @Nullable UUID id) {

    /** The kinds of actor, as stored in {@code audit_log.actor_type}. */
    public enum Type {
        /** A user of the product, acting in an organization. */
        USER("user"),
        /** A staff member, acting through the admin console. */
        STAFF("staff"),
        /** The system itself, for example a scheduled task. */
        SYSTEM("system");

        private final String stored;

        Type(final String stored) {
            this.stored = stored;
        }

        /**
         * Returns the value stored in {@code audit_log.actor_type}.
         *
         * @return the stored value
         */
        public String stored() {
            return stored;
        }
    }

    /**
     * Checks that the system has no ID and every other actor has one.
     *
     * @throws IllegalArgumentException if the ID does not fit the type
     */
    public Actor {
        Objects.requireNonNull(type, "type must not be null");
        if ((type == Type.SYSTEM) != (id == null)) {
            throw new IllegalArgumentException(type == Type.SYSTEM
                    ? "The system actor has no ID."
                    : "A " + type.stored() + " actor needs an ID.");
        }
    }

    /**
     * Returns a user as the actor.
     *
     * @param userId the user
     * @return the actor
     */
    public static Actor user(final UUID userId) {
        return new Actor(Type.USER, Objects.requireNonNull(userId, "userId must not be null"));
    }

    /**
     * Returns a staff member as the actor.
     *
     * @param staffId the staff member
     * @return the actor
     */
    public static Actor staff(final UUID staffId) {
        return new Actor(Type.STAFF, Objects.requireNonNull(staffId, "staffId must not be null"));
    }

    /**
     * Returns the system as the actor.
     *
     * @return the actor
     */
    public static Actor system() {
        return new Actor(Type.SYSTEM, null);
    }
}

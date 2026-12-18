package com.openmetrics.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The rules of an audit record's actor and target, checked before anything is written. */
class ActorAndTargetTests {

    @Nested
    class Actors {

        @Test
        void shouldStoreEachKindOfActorWithItsColumnValue() {
            // GIVEN
            final UUID id = UUID.randomUUID();

            // WHEN / THEN
            assertThat(Actor.user(id)).as("user").isEqualTo(new Actor(Actor.Type.USER, id));
            assertThat(Actor.staff(id)).as("staff").isEqualTo(new Actor(Actor.Type.STAFF, id));
            assertThat(Actor.system()).as("system").isEqualTo(new Actor(Actor.Type.SYSTEM, null));
            assertThat(Actor.Type.USER.stored()).as("stored user").isEqualTo("user");
            assertThat(Actor.Type.STAFF.stored()).as("stored staff").isEqualTo("staff");
            assertThat(Actor.Type.SYSTEM.stored()).as("stored system").isEqualTo("system");
        }

        @Test
        void shouldRejectASystemActorWithAnId() {
            assertThatThrownBy(() -> new Actor(Actor.Type.SYSTEM, UUID.randomUUID()))
                    .as("system with an ID").isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        void shouldRejectAUserOrStaffActorWithoutAnId() {
            assertThatThrownBy(() -> new Actor(Actor.Type.USER, null))
                    .as("user without an ID").isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new Actor(Actor.Type.STAFF, null))
                    .as("staff without an ID").isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    class Targets {

        @ParameterizedTest
        @ValueSource(strings = {"site", "deletion_request", "tracking_key2"})
        void shouldAcceptLowercaseSnakeCaseTypes(final String type) {
            assertThat(new Target(null, type, null).type()).as("type").isEqualTo(type);
        }

        @ParameterizedTest
        @ValueSource(strings = {"", "Site", "tracking-key", "2sites", "site.key", "_site"})
        void shouldRejectOtherTypes(final String type) {
            assertThatThrownBy(() -> new Target(null, type, null))
                    .as("type %s", type).isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        void shouldRejectATypeLongerThanTheColumn() {
            assertThat(new Target(null, "s".repeat(50), null).type()).as("50 characters").hasSize(50);
            assertThatThrownBy(() -> new Target(null, "s".repeat(51), null))
                    .as("51 characters").isInstanceOf(IllegalArgumentException.class);
        }
    }
}

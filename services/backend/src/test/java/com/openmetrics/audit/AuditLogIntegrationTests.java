package com.openmetrics.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openmetrics.AbstractIntegrationTest;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@link AuditLog#record} writes one row per action in the caller's transaction, and only there. Each test uses its
 * own organization ID and deletes its rows afterwards (the table forbids updates, not deletes).
 */
@SpringBootTest
class AuditLogIntegrationTests extends AbstractIntegrationTest {

    @Autowired
    private AuditLog auditLog;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transactions;

    private final UUID organization = UUID.randomUUID();

    @AfterEach
    void deleteRecords() {
        jdbc.update("DELETE FROM audit_log WHERE organization_id = ?", organization);
    }

    @Test
    void shouldRecordAUserActionWithItsTargetAndDetails() {
        // GIVEN
        final UUID user = UUID.randomUUID();
        final UUID site = UUID.randomUUID();

        // WHEN
        transactions.executeWithoutResult(status -> auditLog.record(Actor.user(user), "site.created",
                Target.of(organization, "site", site), Map.of("timezone", "Europe/Berlin")));

        // THEN
        assertThat(jdbc.queryForMap("""
                SELECT actor_type, actor_id, action, target_type, target_id, details ->> 'timezone' AS timezone,
                       request_id
                FROM audit_log WHERE organization_id = ?
                """, organization)).as("record")
                .containsEntry("actor_type", "user")
                .containsEntry("actor_id", user)
                .containsEntry("action", "site.created")
                .containsEntry("target_type", "site")
                .containsEntry("target_id", site)
                .containsEntry("timezone", "Europe/Berlin")
                .containsEntry("request_id", null);
    }

    @Test
    void shouldRecordSystemAndStaffActions() {
        // GIVEN
        final UUID staff = UUID.randomUUID();

        // WHEN
        transactions.executeWithoutResult(status -> {
            auditLog.record(Actor.system(), "salts.rotated", new Target(organization, "site", null), Map.of());
            auditLog.record(Actor.staff(staff), "plan.overridden", Target.of(organization, "organization", organization),
                    Map.of("plan", "pro"));
        });

        // THEN
        final List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT actor_type, actor_id, action FROM audit_log WHERE organization_id = ? ORDER BY action
                """, organization);
        assertThat(rows).as("records").hasSize(2);
        assertThat(rows.get(0)).as("staff record").containsEntry("actor_type", "staff").containsEntry("actor_id", staff)
                .containsEntry("action", "plan.overridden");
        assertThat(rows.get(1)).as("system record").containsEntry("actor_type", "system")
                .containsEntry("actor_id", null).containsEntry("action", "salts.rotated");
    }

    @Test
    void shouldRecordAnActionOutsideAnOrganization() {
        // GIVEN
        final UUID user = UUID.randomUUID();

        // WHEN
        transactions.executeWithoutResult(status -> auditLog.record(Actor.user(user), "user.signed_up",
                new Target(null, "user", user), Map.of()));

        // THEN
        try {
            assertThat(jdbc.queryForObject("SELECT organization_id FROM audit_log WHERE actor_id = ?", UUID.class, user))
                    .as("organization").isNull();
        } finally {
            jdbc.update("DELETE FROM audit_log WHERE actor_id = ?", user);
        }
    }

    @Test
    void shouldRefuseToRecordOutsideATransaction() {
        // WHEN / THEN
        assertThatThrownBy(() -> auditLog.record(Actor.system(), "salts.rotated",
                new Target(organization, "site", null), Map.of()))
                .as("record without a transaction").isInstanceOf(IllegalTransactionStateException.class);
        assertThat(count()).as("records").isZero();
    }

    @Test
    void shouldDropTheRecordWhenTheCallersTransactionRollsBack() {
        // WHEN
        transactions.executeWithoutResult(status -> {
            auditLog.record(Actor.system(), "salts.rotated", new Target(organization, "site", null), Map.of());
            status.setRollbackOnly();
        });

        // THEN
        assertThat(count()).as("records after the rollback").isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"created", "Site.Created", "site.", "site..created", "site-created.x"})
    void shouldRejectAnActionThatIsNotDottedSnakeCase(final String action) {
        // WHEN / THEN
        assertThatThrownBy(() -> transactions.executeWithoutResult(status -> auditLog.record(Actor.system(), action,
                new Target(organization, "site", null), Map.of())))
                .as("action %s", action).isInstanceOf(IllegalArgumentException.class);
        assertThat(count()).as("records").isZero();
    }

    @Test
    void shouldRejectAnActionLongerThanTheColumn() {
        // GIVEN
        final String longest = "a." + "b".repeat(98);

        // WHEN
        transactions.executeWithoutResult(status -> auditLog.record(Actor.system(), longest,
                new Target(organization, "site", null), Map.of()));

        // THEN
        assertThat(count()).as("record with a 100-character action").isOne();
        assertThatThrownBy(() -> transactions.executeWithoutResult(status -> auditLog.record(Actor.system(),
                longest + "b", new Target(organization, "site", null), Map.of())))
                .as("101-character action").isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRecordARepeatedActionOncePerActorAndTargetWithinThePeriod() {
        // GIVEN
        final UUID export = UUID.randomUUID();
        final Target target = Target.of(organization, "export", export);
        final Actor ada = Actor.user(UUID.randomUUID());
        final Actor grace = Actor.user(UUID.randomUUID());

        // WHEN
        final boolean first = auditLog.recordOnce(ada, "export.link_issued", target, Map.of(), Duration.ofDays(1));
        final boolean again = auditLog.recordOnce(ada, "export.link_issued", target, Map.of(), Duration.ofDays(1));
        final boolean otherUser = auditLog.recordOnce(grace, "export.link_issued", target, Map.of(), Duration.ofDays(1));
        final boolean otherTarget = auditLog.recordOnce(ada, "export.link_issued",
                Target.of(organization, "export", UUID.randomUUID()), Map.of(), Duration.ofDays(1));

        // THEN
        assertThat(List.of(first, again, otherUser, otherTarget)).containsExactly(true, false, true, true);
        assertThat(count()).isEqualTo(3);
    }

    @Test
    void shouldRecordARepeatedActionAgainOnceThePeriodHasPassed() throws InterruptedException {
        // GIVEN
        final Target target = Target.of(organization, "export", UUID.randomUUID());
        final Actor ada = Actor.user(UUID.randomUUID());
        auditLog.recordOnce(ada, "export.link_issued", target, Map.of(), Duration.ofSeconds(1));

        // WHEN
        Thread.sleep(1_100);
        final boolean again = auditLog.recordOnce(ada, "export.link_issued", target, Map.of(), Duration.ofSeconds(1));

        // THEN
        assertThat(again).isTrue();
        assertThat(count()).isEqualTo(2);
    }

    @Test
    void shouldRefuseToRecordOnceWithoutATargetId() {
        assertThatThrownBy(() -> auditLog.recordOnce(Actor.system(), "export.link_issued",
                new Target(organization, "export", null), Map.of(), Duration.ofDays(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private int count() {
        final Integer count = jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE organization_id = ?",
                Integer.class, organization);
        return count == null ? 0 : count;
    }
}

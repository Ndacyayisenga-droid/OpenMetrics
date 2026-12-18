package com.openmetrics.audit;

import com.openmetrics.RequestIds;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Appends audit records (PostgreSQL {@code audit_log}): who did what to which resource, and when.
 *
 * <p>Records are written in the caller's transaction, which must exist: a record exists exactly when the change it
 * describes was committed. Its {@code occurred_at} is the transaction's time, the same as the {@code updated_at} of
 * rows the transaction changed, and its {@code request_id} that of the request that made the change
 * ({@link RequestIds}). Records are never changed afterwards.
 */
@Service
public class AuditLog {

    private static final Pattern ACTION = Pattern.compile("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+");

    private final JdbcTemplate jdbc;

    private final JsonMapper json;

    AuditLog(final JdbcTemplate jdbc, final JsonMapper json) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.json = Objects.requireNonNull(json, "json must not be null");
    }

    /**
     * Records an action in the caller's transaction.
     *
     * @param actor who took the action
     * @param action dotted, lowercase and in the past tense, for example {@code site.created} or
     *        {@code tracking_key.rotated}; at most 100 characters
     * @param target the resource acted on
     * @param details what changed; must not contain personal data, IP addresses or secrets
     * @throws IllegalArgumentException if the action does not have the dotted format
     * @throws org.springframework.transaction.IllegalTransactionStateException if the caller has no transaction
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(final Actor actor, final String action, final Target target,
            final Map<String, String> details) {
        Objects.requireNonNull(actor, "actor must not be null");
        Objects.requireNonNull(action, "action must not be null");
        Objects.requireNonNull(target, "target must not be null");
        Objects.requireNonNull(details, "details must not be null");
        if (action.length() > 100 || !ACTION.matcher(action).matches()) {
            throw new IllegalArgumentException(
                    "An action is dotted lowercase snake case, at most 100 characters: " + action);
        }
        jdbc.update("""
                INSERT INTO audit_log (occurred_at, organization_id, actor_type, actor_id, action, target_type, target_id,
                                       details, request_id)
                VALUES (now(), ?, ?, ?, ?, ?, ?, ?::jsonb, ?)
                """, target.organizationId(), actor.type().stored(), actor.id(), action, target.type(), target.id(),
                json.writeValueAsString(details), RequestIds.current().orElse(null));
    }
}

package com.openelements.openmetrics;

import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

/** Evaluates {@link EnabledForRoles} and {@link OnlyInRoles} against the {@code openmetrics.role} property. */
class OnRoleCondition extends SpringBootCondition {

    @Override
    public ConditionOutcome getMatchOutcome(final ConditionContext context, final AnnotatedTypeMetadata metadata) {
        final Map<String, Object> module = metadata.getAnnotationAttributes(EnabledForRoles.class.getName());
        final Map<String, Object> attributes = Objects.requireNonNull(
                module != null ? module : metadata.getAnnotationAttributes(OnlyInRoles.class.getName()),
                "@EnabledForRoles or @OnlyInRoles attributes must not be null");
        final Role[] roles = (Role[]) Objects.requireNonNull(attributes.get("value"), "roles must not be null");
        if (roles.length == 0) {
            throw new IllegalStateException("The role annotation must name at least one role");
        }
        final Role current = Binder.get(context.getEnvironment())
                .bind(OpenMetricsProperties.ROLE_PROPERTY, Role.class)
                .orElse(Role.ALL);
        final String message = "role " + current + ", enabled for " + Arrays.toString(roles);
        return Arrays.stream(roles).anyMatch(current::includes)
                ? ConditionOutcome.match(message)
                : ConditionOutcome.noMatch(message);
    }
}

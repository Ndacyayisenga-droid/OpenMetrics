package com.openelements.openmetrics;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.context.annotation.Conditional;

/**
 * Loads the annotated configuration only when the configured {@link Role} enables one of the given
 * roles. {@link Role#ALL} enables every role.
 *
 * <p>Each module has exactly one configuration annotated with it, which decides in which roles the
 * module runs (docs/ARCHITECTURE.md, section 5.3).
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Conditional(OnRoleCondition.class)
public @interface EnabledForRoles {

    /**
     * The roles in which the annotated configuration is loaded.
     *
     * @return the roles; must not be empty
     */
    Role[] value();
}

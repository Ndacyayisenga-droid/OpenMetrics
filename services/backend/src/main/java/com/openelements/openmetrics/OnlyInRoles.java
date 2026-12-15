package com.openelements.openmetrics;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.context.annotation.Conditional;

/**
 * Loads the annotated component of a module only in some of the module's roles. {@link Role#ALL} enables every
 * role.
 *
 * <p>For modules that run in several roles but have components that need other modules: for example the Sites
 * module runs in {@link Role#INGEST} for tracking-key lookups, while its management API needs the Organizations
 * module, which runs only in {@link Role#APP}. Which roles a module runs in is still decided by its
 * {@link EnabledForRoles} configuration.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Conditional(OnRoleCondition.class)
public @interface OnlyInRoles {

    /**
     * The roles in which the annotated component is loaded.
     *
     * @return the roles; must not be empty
     */
    Role[] value();
}

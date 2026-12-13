package com.openelements.openmetrics.usage;

import com.openelements.openmetrics.EnabledForRoles;
import com.openelements.openmetrics.Role;
import org.springframework.context.annotation.Configuration;

/** Spring configuration of the Usage module; loaded only in the roles that enable the module. */
@Configuration(proxyBeanMethods = false)
@EnabledForRoles({Role.APP, Role.WORKER})
class UsageConfiguration {
}

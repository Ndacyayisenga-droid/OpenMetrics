package com.openmetrics.organizations;

import com.openmetrics.EnabledForRoles;
import com.openmetrics.Role;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

/**
 * Spring configuration of the Organizations module. Loaded only in the roles that enable the module; it scans the
 * module's package, so the module's components load only in those roles too.
 */
@Configuration(proxyBeanMethods = false)
@ComponentScan
@EnabledForRoles({Role.APP})
class OrganizationsConfiguration {
}

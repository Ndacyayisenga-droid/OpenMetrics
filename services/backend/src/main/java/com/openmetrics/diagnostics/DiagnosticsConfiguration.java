package com.openmetrics.diagnostics;

import com.openmetrics.EnabledForRoles;
import com.openmetrics.Role;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

/**
 * Spring configuration of the Diagnostics module. Loaded only in the roles that enable the module; it scans the
 * module's package, so the module's components load only in those roles too.
 */
@Configuration(proxyBeanMethods = false)
@ComponentScan
@EnabledForRoles(Role.APP)
class DiagnosticsConfiguration {
}

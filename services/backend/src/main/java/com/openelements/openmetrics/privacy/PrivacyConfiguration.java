package com.openelements.openmetrics.privacy;

import com.openelements.openmetrics.EnabledForRoles;
import com.openelements.openmetrics.Role;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

/**
 * Spring configuration of the Privacy module. Loaded only in the roles that enable the module; it scans the
 * module's package, so the module's components load only in those roles too.
 */
@Configuration(proxyBeanMethods = false)
@ComponentScan
@EnabledForRoles({Role.APP, Role.INGEST, Role.WORKER})
class PrivacyConfiguration {
}

package com.openelements.openmetrics.privacy;

import com.openelements.openmetrics.EnabledForRoles;
import com.openelements.openmetrics.Role;
import org.springframework.context.annotation.Configuration;

/** Spring configuration of the Privacy module; loaded only in the roles that enable the module. */
@Configuration(proxyBeanMethods = false)
@EnabledForRoles({Role.APP, Role.INGEST, Role.WORKER})
class PrivacyConfiguration {
}

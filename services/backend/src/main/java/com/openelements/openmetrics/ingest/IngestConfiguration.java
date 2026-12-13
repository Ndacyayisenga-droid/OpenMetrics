package com.openelements.openmetrics.ingest;

import com.openelements.openmetrics.EnabledForRoles;
import com.openelements.openmetrics.Role;
import org.springframework.context.annotation.Configuration;

/** Spring configuration of the Ingest module; loaded only in the roles that enable the module. */
@Configuration(proxyBeanMethods = false)
@EnabledForRoles({Role.INGEST})
class IngestConfiguration {
}

package com.openmetrics.operations;

import com.openmetrics.EnabledForRoles;
import com.openmetrics.Role;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

/**
 * Spring configuration of the Operations module. Enabled in every role: each instance reports its own errors and
 * judges its own counters.
 */
@Configuration(proxyBeanMethods = false)
@ComponentScan
@EnabledForRoles({Role.APP, Role.INGEST, Role.WORKER})
class OperationsConfiguration {
}

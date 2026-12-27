package com.openmetrics.exports;

import com.openmetrics.EnabledForRoles;
import com.openmetrics.Role;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

/** The Exports module's beans: the API in the app role, the export job and the cleanup in the worker role. */
@Configuration(proxyBeanMethods = false)
@ComponentScan
@EnabledForRoles({Role.APP, Role.WORKER})
@EnableConfigurationProperties(ExportsProperties.class)
class ExportsConfiguration {
}

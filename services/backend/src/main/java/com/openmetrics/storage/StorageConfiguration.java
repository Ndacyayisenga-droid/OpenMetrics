package com.openmetrics.storage;

import com.openmetrics.EnabledForRoles;
import com.openmetrics.Role;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

/** The Object storage module's beans, in the roles that write (worker) and link to (app) files. */
@Configuration(proxyBeanMethods = false)
@ComponentScan
@EnabledForRoles({Role.APP, Role.WORKER})
@EnableConfigurationProperties(StorageProperties.class)
class StorageConfiguration {
}

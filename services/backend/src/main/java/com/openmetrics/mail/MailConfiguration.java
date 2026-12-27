package com.openmetrics.mail;

import com.openmetrics.EnabledForRoles;
import com.openmetrics.Role;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

/** The Mail module's beans, in the roles that send (app) and deliver (worker) email. */
@Configuration(proxyBeanMethods = false)
@ComponentScan
@EnabledForRoles({Role.APP, Role.WORKER})
@EnableConfigurationProperties(MailProperties.class)
class MailConfiguration {
}

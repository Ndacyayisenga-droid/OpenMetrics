package com.openmetrics;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Turns on {@code @Scheduled} tasks, such as the salt cleanup of the privacy module. Each task decides with
 * {@link OnlyInRoles} in which roles it runs; tasks that must run on one instance at a time run through {@link Jobs}.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class SchedulingConfiguration {
}

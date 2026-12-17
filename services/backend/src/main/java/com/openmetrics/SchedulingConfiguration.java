package com.openmetrics;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Turns on {@code @Scheduled} tasks, such as the salt cleanup of the privacy module. Each task decides with
 * {@link OnlyInRoles} in which roles it runs; #56 adds a database lock so that only one instance runs each task.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class SchedulingConfiguration {
}

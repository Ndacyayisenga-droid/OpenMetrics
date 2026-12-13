package com.openelements.openmetrics;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationExcludeFilter;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.modulith.Modulithic;

/**
 * Entry point of the backend. The same application (and the same container image) runs in every
 * {@link Role}; the {@code openmetrics.role} property selects which modules are enabled.
 *
 * <p>This is {@code @SpringBootApplication} with one more scan filter,
 * {@link ModuleComponentsExcludeFilter}: module components are loaded by their module's
 * {@link EnabledForRoles} configuration, not by the application's scan. {@code @Modulithic} marks it
 * as the root of the Spring Modulith module model.
 */
@SpringBootConfiguration
@EnableAutoConfiguration
@ComponentScan(excludeFilters = {
    @ComponentScan.Filter(type = FilterType.CUSTOM, classes = TypeExcludeFilter.class),
    @ComponentScan.Filter(type = FilterType.CUSTOM, classes = AutoConfigurationExcludeFilter.class),
    @ComponentScan.Filter(type = FilterType.CUSTOM, classes = ModuleComponentsExcludeFilter.class)
})
@ConfigurationPropertiesScan
@Modulithic
public class OpenMetricsApplication {

    /**
     * Starts the backend.
     *
     * @param args the command-line arguments, passed on to Spring Boot
     */
    public static void main(final String[] args) {
        SpringApplication.run(OpenMetricsApplication.class, args);
    }
}

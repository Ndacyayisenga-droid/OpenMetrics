package com.openelements.openmetrics;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Entry point of the backend. The same application (and the same container image) runs in every
 * {@link Role}; the {@code openmetrics.role} property selects which modules are enabled.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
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

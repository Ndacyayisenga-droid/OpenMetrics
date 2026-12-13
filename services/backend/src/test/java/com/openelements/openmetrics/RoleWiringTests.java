package com.openelements.openmetrics;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

/** Verifies that each role loads only its modules (stub mapping, docs/ARCHITECTURE.md section 5.3). */
class RoleWiringTests {

    private static final List<String> ALL_MODULES =
            List.of("audit", "identity", "ingest", "organizations", "privacy", "sites", "stats", "usage");

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withUserConfiguration(ModuleConfigurations.class);

    /** Scans only the module configurations, so the role decides which of them are loaded. */
    @Configuration(proxyBeanMethods = false)
    @ComponentScan(
            basePackageClasses = OpenMetricsApplication.class,
            useDefaultFilters = false,
            includeFilters = @ComponentScan.Filter(EnabledForRoles.class))
    static class ModuleConfigurations {
    }

    private static String beanName(final String module) {
        return module + "Configuration";
    }

    @Test
    void shouldLoadEveryModuleWithoutARole() {
        runner.run(context -> {
            // THEN
            for (final String module : ALL_MODULES) {
                assertThat(context).as("module %s without a role", module).hasBean(beanName(module));
            }
        });
    }

    @ParameterizedTest
    @CsvSource({"all, true", "app, true", "ingest, false", "worker, false"})
    void shouldLoadModuleComponentsOnlyWithTheirModule(final String role, final boolean expected) {
        runner.withPropertyValues("openmetrics.role=" + role).run(context -> {
            // THEN: MeController belongs to the identity module.
            if (expected) {
                assertThat(context).as("identity's MeController in role %s", role).hasBean("meController");
            } else {
                assertThat(context).as("identity's MeController in role %s", role).doesNotHaveBean("meController");
            }
        });
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "all    | audit identity ingest organizations privacy sites stats usage",
        "app    | audit identity organizations privacy sites stats usage",
        "ingest | ingest privacy sites",
        "worker | audit privacy stats usage"
    })
    void shouldLoadOnlyTheModulesOfTheRole(final String role, final String modules) {
        // GIVEN
        final List<String> expected = Arrays.asList(modules.split(" "));

        runner.withPropertyValues("openmetrics.role=" + role).run(context -> {
            // THEN
            for (final String module : ALL_MODULES) {
                if (expected.contains(module)) {
                    assertThat(context).as("module %s in role %s", module, role).hasBean(beanName(module));
                } else {
                    assertThat(context).as("module %s in role %s", module, role).doesNotHaveBean(beanName(module));
                }
            }
        });
    }
}

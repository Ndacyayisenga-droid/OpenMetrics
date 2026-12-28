package com.openmetrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.core.importer.ImportOption;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModule;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.core.Violations;

/**
 * Verifies the module boundaries (docs/ARCHITECTURE.md, section 5.3): modules talk only through
 * their published interfaces, and ingest only through the named interfaces it is allowed to use.
 */
class ModuleBoundaryTests {

    private static final String FIXTURES = "com.openmetricsfixtures.boundary.";

    private static ApplicationModules fixture(final String name) {
        return ApplicationModules.of(FIXTURES + name, ImportOption.Predefined.ONLY_INCLUDE_TESTS);
    }

    @Nested
    class Application {

        private final ApplicationModules modules = ApplicationModules.of(OpenMetricsApplication.class);

        @Test
        void shouldHaveThePhaseOneModules() {
            // WHEN
            final List<String> names =
                    modules.stream().map(module -> module.getIdentifier().toString()).sorted().toList();

            // THEN
            assertThat(names).as("module names").containsExactly(
                    "admin", "api", "audit", "billing", "diagnostics", "explorer", "exports", "identity", "imports", "ingest", "jobs", "keys", "mail", "notifications", "operations", "organizations", "plans", "privacy", "schemas", "sites", "stats", "storage", "support",
                    "teams", "usage");
        }

        @Test
        void shouldShareTheGeneratedApiContractWithEveryModule() {
            // WHEN
            final ApplicationModule api = modules.getModuleByName("api").orElseThrow();

            // THEN
            assertThat(api.isOpen()).as("the api module is open").isTrue();
        }

        @Test
        void shouldRespectModuleBoundaries() {
            // WHEN / THEN
            assertThatCode(modules::verify).as("module verification").doesNotThrowAnyException();
        }

        @Test
        void shouldAllowIngestOnlyTheTrackingKeySaltSchemaAndQuotaInterfaces() throws ClassNotFoundException {
            // GIVEN
            final ApplicationModule sites = modules.getModuleByName("sites").orElseThrow();
            final ApplicationModule privacy = modules.getModuleByName("privacy").orElseThrow();
            final ApplicationModule schemas = modules.getModuleByName("schemas").orElseThrow();
            final ApplicationModule usage = modules.getModuleByName("usage").orElseThrow();

            // WHEN
            final org.springframework.modulith.ApplicationModule ingest =
                    Class.forName("com.openmetrics.ingest.package-info")
                            .getAnnotation(org.springframework.modulith.ApplicationModule.class);

            // THEN
            assertThat(ingest.allowedDependencies()).as("allowed dependencies of ingest")
                    .containsExactlyInAnyOrder("sites :: tracking-keys", "privacy :: salts", "schemas :: lookup", "keys",
                            "usage :: quotas");
            assertThat(sites.getNamedInterfaces().getByName("tracking-keys")).as("sites :: tracking-keys")
                    .isPresent();
            assertThat(privacy.getNamedInterfaces().getByName("salts")).as("privacy :: salts").isPresent();
            assertThat(schemas.getNamedInterfaces().getByName("lookup")).as("schemas :: lookup").isPresent();
            assertThat(usage.getNamedInterfaces().getByName("quotas")).as("usage :: quotas").isPresent();
        }
    }

    @Nested
    class Fixtures {

        @Test
        void shouldFailWhenAModuleUsesAnotherModulesInternalClass() {
            // GIVEN
            final ApplicationModules modules = fixture("internalaccess");

            // WHEN / THEN
            assertThatThrownBy(modules::verify)
                    .as("verifying a module that uses billing.internal.InvoiceCalculator")
                    .isInstanceOf(Violations.class)
                    .hasMessageContaining("non-exposed type")
                    .hasMessageContaining("InvoiceCalculator");
        }

        @Test
        void shouldPassWhenAModuleUsesAnotherModulesPublishedType() {
            // GIVEN
            final ApplicationModules modules = fixture("publicaccess");

            // WHEN / THEN
            assertThatCode(modules::verify).as("verifying a module that uses billing.InvoiceService")
                    .doesNotThrowAnyException();
        }

        @Test
        void shouldFailWhenAModuleUsesAModuleItIsNotAllowedToDependOn() {
            // GIVEN
            final ApplicationModules modules = fixture("restricted");

            // WHEN / THEN
            assertThatThrownBy(modules::verify)
                    .as("verifying orders, which may depend on catalog only, using billing")
                    .isInstanceOf(Violations.class)
                    .hasMessageContaining("depends on module 'billing'")
                    .hasMessageContaining("Allowed targets: catalog");
        }
    }
}

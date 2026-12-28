package com.openmetrics;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.explorer.ExplorerProperties;
import com.openmetrics.identity.IdentityAdminProperties;
import com.openmetrics.identity.IdentityProperties;
import com.openmetrics.identity.TermsProperties;
import com.openmetrics.ingest.IngestProperties;
import com.openmetrics.keys.KeysProperties;
import com.openmetrics.operations.OperationsProperties;
import com.openmetrics.privacy.PrivacyProperties;
import com.openmetrics.stats.FxRatesProperties;
import com.openmetrics.stats.ReportScheduleProperties;
import com.openmetrics.stats.SharingProperties;
import com.openmetrics.stats.StatsProperties;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import tools.jackson.databind.json.JsonMapper;

/** Verifies that each role loads only its modules (stub mapping, docs/ARCHITECTURE.md section 5.3). */
class RoleWiringTests {

    private static final List<String> ALL_MODULES =
            List.of("admin", "audit", "billing", "diagnostics", "explorer", "exports", "identity", "imports", "ingest", "keys", "mail", "notifications", "operations", "organizations", "plans", "privacy", "schemas", "sites",
                    "stats", "storage", "support", "teams", "usage");

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withUserConfiguration(ModuleConfigurations.class, Infrastructure.class)
            .withPropertyValues(
                    "openmetrics.identity.issuer=https://issuer.test",
                    "openmetrics.identity.userinfo-uri=https://issuer.test/oidc/v1/userinfo",
                    "openmetrics.identity.account-management-url=https://issuer.test/ui/console/users/me");

    /** Scans only the module configurations, so the role decides which of them are loaded. */
    @Configuration(proxyBeanMethods = false)
    @ComponentScan(
            basePackageClasses = OpenMetricsApplication.class,
            useDefaultFilters = false,
            includeFilters = @ComponentScan.Filter(EnabledForRoles.class))
    static class ModuleConfigurations {
    }

    /** Stands in for the infrastructure that Spring Boot's auto-configuration provides to the modules. */
    @Configuration(proxyBeanMethods = false)
    @EnableWebSecurity
    @EnableConfigurationProperties({ExplorerProperties.class, IdentityProperties.class, IdentityAdminProperties.class, TermsProperties.class, IngestProperties.class, KeysProperties.class,
            OperationsProperties.class,
            PrivacyProperties.class, StatsProperties.class, FxRatesProperties.class,
            ReportScheduleProperties.class, SharingProperties.class})
    static class Infrastructure {

        @Bean
        SimpleDriverDataSource dataSource() {
            return new SimpleDriverDataSource();
        }

        /** Like the real one (ClickHouseConfiguration): qualified and never injected without the qualifier. */
        @Bean(defaultCandidate = false)
        @ClickHouse
        DataSource clickHouseDataSource() {
            return new SimpleDriverDataSource();
        }

        @Bean
        JdbcTemplate jdbcTemplate(final SimpleDriverDataSource dataSource) {
            return new JdbcTemplate(dataSource);
        }

        @Bean
        PlatformTransactionManager transactionManager(final SimpleDriverDataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }

        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }

        /** Like the real one (ClockConfiguration). */
        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }

        @Bean
        Jobs jobs(final JdbcTemplate jdbc, final MeterRegistry meters) {
            return new Jobs(jdbc, meters);
        }

        @Bean
        JsonMapper jsonMapper() {
            return JsonMapper.builder().build();
        }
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
    @CsvSource({"all, true", "app, false", "ingest, true", "worker, false"})
    void shouldServeTheTrackingEndpointOnlyInTheIngestRoles(final String role, final boolean expected) {
        runner.withPropertyValues("openmetrics.role=" + role).run(context -> {
            // THEN: TrackingController and its security chain belong to the ingest module.
            if (expected) {
                assertThat(context).as("trackingController in role %s", role).hasBean("trackingController")
                        .hasBean("ingestSecurityFilterChain");
            } else {
                assertThat(context).as("trackingController in role %s", role).doesNotHaveBean("trackingController")
                        .doesNotHaveBean("ingestSecurityFilterChain");
            }
        });
    }

    @ParameterizedTest
    @CsvSource({"all, true", "app, true", "ingest, false"})
    void shouldLoadComponentsMarkedOnlyInRolesOnlyInThoseRoles(final String role, final boolean expected) {
        runner.withPropertyValues("openmetrics.role=" + role).run(context -> {
            // THEN: the sites module runs in app and ingest, its management API (@OnlyInRoles(APP)) only in app.
            assertThat(context).as("sites module in role %s", role).hasBean(beanName("sites"));
            if (expected) {
                assertThat(context).as("sitesController in role %s", role).hasBean("sitesController");
            } else {
                assertThat(context).as("sitesController in role %s", role).doesNotHaveBean("sitesController");
            }
        });
    }

    @ParameterizedTest
    @CsvSource({"all, true", "app, false", "ingest, false", "worker, true"})
    void shouldRunThePrivacyJobsOnlyInTheWorkerRoles(final String role, final boolean expected) {
        runner.withPropertyValues("openmetrics.role=" + role).run(context -> {
            // THEN: the privacy module runs in every role, its jobs (@OnlyInRoles(WORKER)) only in worker
            assertThat(context).as("privacy module in role %s", role).hasBean(beanName("privacy"));
            if (expected) {
                assertThat(context).as("privacy jobs in role %s", role).hasBean("saltCleanup")
                        .hasBean("deletionScheduling").hasBean("deletionExecution").hasBean("postgresSiteData")
                        .hasBean("clickHouseSiteData").hasBean("queryCacheSiteData");
            } else {
                assertThat(context).as("privacy jobs in role %s", role).doesNotHaveBean("saltCleanup")
                        .doesNotHaveBean("deletionScheduling").doesNotHaveBean("deletionExecution")
                        .doesNotHaveBean("postgresSiteData").doesNotHaveBean("clickHouseSiteData")
                        .doesNotHaveBean("queryCacheSiteData");
            }
        });
    }

    @ParameterizedTest
    @CsvSource({"all, true", "app, true", "ingest, false", "worker, true"})
    void shouldRequestDeletionsOnlyWhereTheAuditModuleRuns(final String role, final boolean expected) {
        runner.withPropertyValues("openmetrics.role=" + role).run(context -> {
            // THEN: deletion requests (@OnlyInRoles(APP, WORKER)) write audit records, so they load with the audit module
            assertThat(context).as("privacy module in role %s", role).hasBean(beanName("privacy"));
            if (expected) {
                assertThat(context).as("deletionRequests in role %s", role).hasBean("deletionRequests")
                        .hasBean(beanName("audit"));
            } else {
                assertThat(context).as("deletionRequests in role %s", role).doesNotHaveBean("deletionRequests");
            }
            if (List.of("all", "app").contains(role)) {
                assertThat(context).as("deletionRequestsController in role %s", role)
                        .hasBean("deletionRequestsController").hasBean("privacyExceptionHandler")
                        .hasBean("accountDeletions");
            } else {
                assertThat(context).as("deletionRequestsController in role %s", role)
                        .doesNotHaveBean("deletionRequestsController").doesNotHaveBean("privacyExceptionHandler")
                        .doesNotHaveBean("accountDeletions");
            }
        });
    }

    @ParameterizedTest
    @CsvSource({"all, true", "app, false", "worker, true"})
    void shouldBuildTheDailyRollupOnlyInTheWorkerRoles(final String role, final boolean expected) {
        runner.withPropertyValues("openmetrics.role=" + role).run(context -> {
            // THEN: the rollup and reference-rate jobs (@OnlyInRoles(WORKER)) run where the jobs run
            if (expected) {
                assertThat(context).as("dailyRollup in role %s", role).hasBean("dailyRollup").hasBean("fxRates");
            } else {
                assertThat(context).as("dailyRollup in role %s", role).doesNotHaveBean("dailyRollup")
                        .doesNotHaveBean("fxRates");
            }
        });
    }

    @ParameterizedTest
    @CsvSource({"all, true", "app, false", "ingest, false", "worker, true"})
    void shouldMeterUsageInTheWorkerRolesAndServeItInTheAppRoles(final String role, final boolean expected) {
        runner.withPropertyValues("openmetrics.role=" + role).run(context -> {
            // THEN: the metering job (@OnlyInRoles(WORKER)) runs where the jobs run, the usage API (@OnlyInRoles(APP)) where
            // the API runs; ingest counts where ingest runs
            if (expected) {
                assertThat(context).as("usageMetering in role %s", role).hasBean("usageMetering");
            } else {
                assertThat(context).as("usageMetering in role %s", role).doesNotHaveBean("usageMetering");
            }
            if (List.of("all", "app").contains(role)) {
                assertThat(context).as("usageController in role %s", role).hasBean("usageController");
            } else {
                assertThat(context).as("usageController in role %s", role).doesNotHaveBean("usageController");
            }
            if (List.of("all", "ingest").contains(role)) {
                assertThat(context).as("ingestCounts in role %s", role).hasBean("ingestCounts");
            } else {
                assertThat(context).as("ingestCounts in role %s", role).doesNotHaveBean("ingestCounts");
            }
            // the quota states are kept where the jobs and the API run; ingest only reads them (QuotaLookup)
            if (List.of("all", "app", "worker").contains(role)) {
                assertThat(context).as("quotas in role %s", role).hasBean("quotas");
            } else {
                assertThat(context).as("quotas in role %s", role).doesNotHaveBean("quotas");
            }
            assertThat(context).as("quotaLookup in role %s", role).hasBean("quotaLookup");
        });
    }

    @ParameterizedTest
    @CsvSource({"all, true, true", "app, true, false", "worker, false, true"})
    void shouldServeStatsInTheAppRolesAndSendScheduledReportsInTheWorkerRoles(final String role, final boolean app,
            final boolean worker) {
        runner.withPropertyValues("openmetrics.role=" + role).run(context -> {
            // THEN: the stats module runs in app and worker, and so do its queries; its API (@OnlyInRoles(APP)) only
            // in app, and the scheduled report emails (@OnlyInRoles(WORKER)) only in worker
            assertThat(context).as("stats module in role %s", role).hasBean(beanName("stats"));
            assertThat(context).as("statsRepository in role %s", role).hasBean("statsRepository");
            for (final String bean : List.of("statsController", "statsQueryConverters", "reportSchedules",
                    "reportEmailsController")) {
                if (app) {
                    assertThat(context).as("%s in role %s", bean, role).hasBean(bean);
                } else {
                    assertThat(context).as("%s in role %s", bean, role).doesNotHaveBean(bean);
                }
            }
            for (final String bean : List.of("reportScheduling", "reportDigest")) {
                if (worker) {
                    assertThat(context).as("%s in role %s", bean, role).hasBean(bean);
                } else {
                    assertThat(context).as("%s in role %s", bean, role).doesNotHaveBean(bean);
                }
            }
        });
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "all    | admin audit billing diagnostics explorer exports identity imports ingest keys mail notifications operations organizations plans privacy schemas sites stats storage support teams usage",
        "app    | admin audit billing diagnostics explorer exports identity imports keys mail notifications operations organizations plans privacy schemas sites stats storage support teams usage",
        "ingest | ingest keys operations privacy schemas sites usage",
        "worker | admin audit billing exports imports mail notifications operations plans privacy stats storage teams usage"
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

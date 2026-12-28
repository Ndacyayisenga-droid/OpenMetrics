package com.openmetrics.plans;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Every feature gate goes through {@link Entitlements} (docs/ARCHITECTURE.md section 11.3): no code outside the plans
 * module reads the plan tables, compares plan ids or names a plan.
 */
class PlanChecksTests {

    private static final Path SOURCES = Path.of("src", "main", "java", "com", "openmetrics");

    private static final Path PLANS = SOURCES.resolve("plans");

    /** SQL on the plan tables, a comparison of plan ids, or a plan's id in the code. */
    private static final Pattern PLAN_CHECK = Pattern.compile(
            "(?i)\\b(FROM|JOIN|INTO|UPDATE)\\s+(plans|entitlements|subscriptions)\\b"
                    + "|plan(Id|\\(\\)\\.id)\\(\\)\\s*\\.equals|\\.equals\\(\\s*\\w*\\.?plan(Id)?\\(\\)"
                    + "|\"early_access\"");

    @Test
    void shouldFindNoPlanCheckOutsideThePlansModule() {
        // WHEN
        final List<String> checks = sources().filter(file -> !file.startsWith(PLANS))
                .filter(file -> PLAN_CHECK.matcher(read(file)).find()).map(Path::toString).toList();

        // THEN
        assertThat(checks).as("files that check plans themselves instead of asking Entitlements").isEmpty();
    }

    @Test
    void shouldRecogniseAPlanCheck() {
        // THEN: the pattern finds what it is meant to find
        assertThat(PLAN_CHECK.matcher("SELECT plan_id FROM subscriptions WHERE organization_id = ?").find())
                .as("a query of the subscriptions").isTrue();
        assertThat(PLAN_CHECK.matcher("LEFT JOIN entitlements e ON e.plan_id = p.id").find())
                .as("a join of the entitlements").isTrue();
        assertThat(PLAN_CHECK.matcher("if (plan().id().equals(other))").find()).as("a comparison of plan ids")
                .isTrue();
        assertThat(PLAN_CHECK.matcher("if (\"early_access\".equals(id))").find()).as("a plan's id").isTrue();
        assertThat(PLAN_CHECK.matcher("entitlements.allowance(organizationId, Feature.API_KEYS)").find())
                .as("asking Entitlements").isFalse();
        assertThat(PLAN_CHECK.matcher("Entitlements.java").find()).as("the plans module itself is scanned")
                .isFalse();
        assertThat(sources().anyMatch(file -> file.startsWith(PLANS) && PLAN_CHECK.matcher(read(file)).find()))
                .as("the plans module reads the plan tables").isTrue();
    }

    private static Stream<Path> sources() {
        try {
            return Files.walk(SOURCES).filter(file -> file.toString().endsWith(".java")).toList().stream();
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static String read(final Path file) {
        try {
            return Files.readString(file);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}

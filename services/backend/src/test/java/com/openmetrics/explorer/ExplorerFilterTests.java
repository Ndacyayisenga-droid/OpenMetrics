package com.openmetrics.explorer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openmetrics.api.model.ExplorerEvent;
import com.openmetrics.api.model.ExplorerEventUtm;
import com.openmetrics.api.model.ExplorerUrlPart;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** {@link ExplorerFilter}: what the stream sends, and the conditions the list adds. */
class ExplorerFilterTests {

    private static final ExplorerEvent EVENT = new ExplorerEvent(UUID.randomUUID(), "signup", "production",
            OffsetDateTime.of(2026, 12, 30, 12, 0, 0, 0, ZoneOffset.UTC),
            OffsetDateTime.of(2026, 12, 30, 12, 0, 0, 0, ZoneOffset.UTC),
            new ExplorerUrlPart("example.com", "/Pricing/Teams"), new ExplorerUrlPart(null, null), "direct",
            new ExplorerEventUtm(null, null, null, null, null), "DE", null, null, "Firefox", "120", "Linux", null,
            "desktop", false, Map.of("plan", "pro", "seats", 5, "price", 9.5, "trial", true, "tags", List.of("a", "b")),
            null, null, ExplorerEvent.ValidationStatusEnum.UNVALIDATED);

    @Test
    void shouldMatchEveryEventWithoutFilters() {
        assertThat(ExplorerFilter.NONE.matches(EVENT)).isTrue();
        assertThat(ExplorerFilter.NONE.sql(new ArrayList<>())).isEmpty();
    }

    @Test
    void shouldMatchOnlyEventsThatMatchEveryFilter() {
        assertThat(ExplorerFilter.of("signup", "pricing", "DE", "plan:pro").matches(EVENT)).as("all").isTrue();
        assertThat(ExplorerFilter.of("pageview", null, null, null).matches(EVENT)).as("another name").isFalse();
        assertThat(ExplorerFilter.of(null, "/docs", null, null).matches(EVENT)).as("another path").isFalse();
        assertThat(ExplorerFilter.of(null, null, "FR", null).matches(EVENT)).as("another country").isFalse();
        assertThat(ExplorerFilter.of("signup", "pricing", "FR", null).matches(EVENT)).as("one differs").isFalse();
    }

    @Test
    void shouldMatchAPropertyOfEachType() {
        assertThat(matches("plan:pro")).as("string").isTrue();
        assertThat(matches("plan:Pro")).as("string, other case").isFalse();
        assertThat(matches("seats:5")).as("integer").isTrue();
        assertThat(matches("seats:5.0")).as("integer as decimal").isTrue();
        assertThat(matches("price:9.50")).as("decimal").isTrue();
        assertThat(matches("price:9")).as("other number").isFalse();
        assertThat(matches("trial:true")).as("boolean").isTrue();
        assertThat(matches("trial:false")).as("other boolean").isFalse();
        assertThat(matches("tags:b")).as("array item").isTrue();
        assertThat(matches("tags:c")).as("not in the array").isFalse();
        assertThat(matches("missing:x")).as("no such property").isFalse();
        assertThat(matches("note:a:b")).as("value with a colon, no such property").isFalse();
    }

    @Test
    void shouldSplitThePropertyAtTheFirstColon() {
        final ExplorerFilter filter = ExplorerFilter.of(null, null, null, "url:https://example.com");

        assertThat(filter.propertyName()).isEqualTo("url");
        assertThat(filter.propertyValue()).isEqualTo("https://example.com");
        assertThatThrownBy(() -> ExplorerFilter.of(null, null, null, "plan")).isInstanceOf(
                IllegalArgumentException.class);
        assertThatThrownBy(() -> ExplorerFilter.of(null, null, null, ":pro")).isInstanceOf(
                IllegalArgumentException.class);
    }

    @Test
    void shouldBindEveryValueAsAnArgument() {
        // GIVEN
        final List<Object> arguments = new ArrayList<>();

        // WHEN
        final String sql = ExplorerFilter.of("signup", "x' OR 1=1", "DE", "seats:5").sql(arguments);

        // THEN
        assertThat(sql).doesNotContain("x' OR").contains("positionCaseInsensitiveUTF8(pathname, ?)", "props_number");
        assertThat(sql).doesNotContain("props_bool");
        assertThat(arguments).containsExactly("signup", "x' OR 1=1", "DE", "seats", "5", "seats", "5", "seats",
                "seats", "5");
    }

    private static boolean matches(final String property) {
        return ExplorerFilter.of(null, null, null, property).matches(EVENT);
    }
}

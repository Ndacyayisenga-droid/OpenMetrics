package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openmetrics.FieldError;
import com.openmetrics.ValidationFailedException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RowCursorTests {

    private static String encoded(final String plain) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(plain.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void shouldStartAtTheFirstRowWithoutACursor() {
        assertThat(RowCursor.offset(null)).isZero();
    }

    @Test
    void shouldReadTheCursorItIssued() {
        // WHEN
        final String cursor = RowCursor.next(20, 10, true);

        // THEN
        assertThat(cursor).as("cursor").isNotNull().doesNotContain("30");
        assertThat(RowCursor.offset(cursor)).as("offset").isEqualTo(30);
    }

    @Test
    void shouldIssueNoCursorOnTheLastPage() {
        assertThat(RowCursor.next(20, 7, false)).isNull();
    }

    @Test
    void shouldEndPagesAtTheMaximumOffset() {
        assertThat(RowCursor.offset(RowCursor.next(RowCursor.MAX_OFFSET - 10, 10, true)))
                .isEqualTo(RowCursor.MAX_OFFSET);
        assertThat(RowCursor.next(RowCursor.MAX_OFFSET - 10, 11, true)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"not base64!", "bm9wZQ", "o:0", "o:-5", "o:10001", "o:abc", "x:10", "o:"})
    void shouldRefuseACursorItDidNotIssue(final String cursor) {
        final String value = cursor.startsWith("o:") || cursor.startsWith("x:") ? encoded(cursor) : cursor;
        assertThatThrownBy(() -> RowCursor.offset(value))
                .isInstanceOfSatisfying(ValidationFailedException.class, exception -> assertThat(exception.errors())
                        .extracting(FieldError::pointer, FieldError::code)
                        .containsExactly(org.assertj.core.groups.Tuple.tuple("#/query/cursor",
                                FieldError.INVALID_FORMAT)));
    }
}

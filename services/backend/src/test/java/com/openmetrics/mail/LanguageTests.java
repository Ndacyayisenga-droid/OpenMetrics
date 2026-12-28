package com.openmetrics.mail;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class LanguageTests {

    @ParameterizedTest
    @CsvSource({"de, DE", "de-DE, DE", "DE-ch, DE", "de_AT, DE", "en, EN", "en-US, EN", "fr, EN", "'', EN",
            "denmark, EN"})
    void shouldFindTheLanguageOfATag(final String tag, final Language expected) {
        // THEN
        assertThat(Language.of(tag)).isEqualTo(expected);
    }

    @Test
    void shouldFallBackToEnglishWithoutATag() {
        // THEN
        assertThat(Language.of(null)).isEqualTo(Language.EN);
    }

    @Test
    void shouldFormatInEnglish() {
        // GIVEN
        final Language language = Language.EN;

        // THEN
        assertThat(language.day(LocalDate.of(2027, 3, 3))).isEqualTo("3 March 2027");
        assertThat(language.time(LocalDateTime.of(2027, 3, 3, 14, 5))).isEqualTo("3 March 2027, 14:05 UTC");
        assertThat(language.integer(1234567)).isEqualTo("1,234,567");
        assertThat(language.text("Hello", "Guten Tag")).isEqualTo("Hello");
        assertThat(language.tag()).isEqualTo("en");
    }

    @Test
    void shouldFormatInGerman() {
        // GIVEN
        final Language language = Language.DE;

        // THEN
        assertThat(language.day(LocalDate.of(2027, 3, 3))).isEqualTo("3. März 2027");
        assertThat(language.time(LocalDateTime.of(2027, 3, 3, 14, 5))).isEqualTo("3. März 2027, 14:05 UTC");
        assertThat(language.integer(1234567)).isEqualTo("1.234.567");
        assertThat(language.text("Hello", "Guten Tag")).isEqualTo("Guten Tag");
        assertThat(language.tag()).isEqualTo("de");
    }
}

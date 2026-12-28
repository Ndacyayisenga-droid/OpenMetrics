package com.openmetrics.mail;

import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAccessor;
import java.util.Locale;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * A language the backend writes emails and notifications in: the user's {@code users.locale}, English when it is
 * neither English nor German.
 */
public enum Language {

    /** English, the default. */
    EN("en", Locale.ENGLISH, "d MMMM yyyy"),

    /** German, with the formal "Sie". */
    DE("de", Locale.GERMAN, "d. MMMM yyyy");

    private final String tag;

    private final Locale locale;

    private final DateTimeFormatter day;

    private final DateTimeFormatter time;

    Language(final String tag, final Locale locale, final String dayPattern) {
        this.tag = tag;
        this.locale = locale;
        this.day = DateTimeFormatter.ofPattern(dayPattern, locale);
        this.time = DateTimeFormatter.ofPattern(dayPattern + ", HH:mm 'UTC'", locale);
    }

    /**
     * Returns the language of a language tag.
     *
     * @param tag a tag such as {@code de-CH}, or null
     * @return German for any German tag, otherwise English
     */
    public static Language of(final @Nullable String tag) {
        if (tag == null) {
            return EN;
        }
        final String primary = tag.strip().toLowerCase(Locale.ROOT);
        return primary.equals("de") || primary.startsWith("de-") || primary.startsWith("de_") ? DE : EN;
    }

    /**
     * Returns the language's tag.
     *
     * @return {@code en} or {@code de}
     */
    public String tag() {
        return tag;
    }

    /**
     * Returns the locale for formatting.
     *
     * @return the locale
     */
    public Locale locale() {
        return locale;
    }

    /**
     * Picks the text in this language.
     *
     * @param english the English text
     * @param german the German text
     * @return one of them
     */
    public String text(final String english, final String german) {
        Objects.requireNonNull(english, "english must not be null");
        Objects.requireNonNull(german, "german must not be null");
        return this == DE ? german : english;
    }

    /**
     * Formats a day, such as {@code 3 March 2027} or {@code 3. März 2027}.
     *
     * @param date a date, or a date-time whose date is used
     * @return the day
     */
    public String day(final TemporalAccessor date) {
        return day.format(Objects.requireNonNull(date, "date must not be null"));
    }

    /**
     * Formats a moment in UTC, such as {@code 3 March 2027, 14:00 UTC}.
     *
     * @param dateTime a date-time in UTC
     * @return the day and time
     */
    public String time(final TemporalAccessor dateTime) {
        return time.format(Objects.requireNonNull(dateTime, "dateTime must not be null"));
    }

    /**
     * Formats a whole number with grouping, such as {@code 1,234} or {@code 1.234}.
     *
     * @param value the number
     * @return the formatted number
     */
    public String integer(final long value) {
        return NumberFormat.getIntegerInstance(locale).format(value);
    }
}

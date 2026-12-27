package com.openmetrics.imports;

import com.openmetrics.ingest.EventImports;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/** What the readers of the file formats ({@link CsvRows}, {@link Ga4Rows}) make of each row. */
final class ImportRows {

    private ImportRows() {
    }

    /** One row of a file. */
    sealed interface Parsed {

        /** The row's number in the file, from 1, without a CSV header. */
        long row();
    }

    /**
     * A row that is an event.
     *
     * @param row its number
     * @param event the event
     */
    record Event(long row, EventImports.Row event) implements Parsed {

        /** Checks that the event is not null. */
        Event {
            Objects.requireNonNull(event, "event must not be null");
        }
    }

    /**
     * A row that the format has but Open Metrics does not import, such as GA4's {@code session_start}.
     *
     * @param row its number
     */
    record Skipped(long row) implements Parsed {
    }

    /**
     * A row that cannot be read as an event.
     *
     * @param row its number
     * @param field the field at fault, or {@code null} for the whole row
     * @param message why, without the value
     */
    record Bad(long row, @Nullable String field, String message) implements Parsed {

        /** Checks that the message is not null. */
        Bad {
            Objects.requireNonNull(message, "message must not be null");
        }
    }

    /** Reads one file format. */
    interface Reader {

        /**
         * Reads every row of a file.
         *
         * @param in the file, closed by the caller
         * @param sink gets each row in order
         * @throws UnreadableFileException if the file as a whole is not of the format
         * @throws IOException if the file cannot be read
         */
        void read(InputStream in, Consumer<Parsed> sink) throws IOException;
    }

    /** The file as a whole is not of its format; the message says why, for people. */
    static final class UnreadableFileException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        UnreadableFileException(final String message) {
            super(message);
        }
    }
}

package com.openmetrics.imports;

import com.openmetrics.ingest.EventImports;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the documented CSV format (docs-site, "Import data"): RFC 4180, UTF-8, comma-separated, with a header row
 * that names the columns in any order. {@code timestamp} (ISO 8601 with an offset), {@code name} and
 * {@code visitor_id} are required; every other column is optional, and an unknown column makes the file unreadable,
 * so that a misspelt column is never ignored. Empty values mean unknown; {@code properties} is a JSON object.
 */
final class CsvRows implements ImportRows.Reader {

    /** Columns every file has. */
    static final List<String> REQUIRED = List.of("timestamp", "name", "visitor_id");

    /** Columns a file may have. */
    static final List<String> OPTIONAL = List.of("url", "referrer", "country_code", "region", "city", "browser",
            "browser_version", "os", "os_version", "device_type", "revenue_amount", "revenue_currency", "properties");

    /** The longest record, so that a file without line breaks cannot fill the memory. */
    static final int MAX_RECORD_CHARS = 1_048_576;

    private static final int BUFFER_CHARS = 65_536;

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Override
    public void read(final InputStream in, final Consumer<ImportRows.Parsed> sink) throws IOException {
        final Records records = new Records(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8
                .newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)),
                BUFFER_CHARS));
        try {
            final List<String> header = records.next();
            if (header == null) {
                throw new ImportRows.UnreadableFileException("The file is empty: it needs a header row.");
            }
            final Map<String, Integer> columns = columns(header);
            long row = 0;
            for (List<String> fields = records.next(); fields != null; fields = records.next()) {
                if (fields.size() == 1 && fields.getFirst().isEmpty()) {
                    continue;
                }
                row++;
                if (fields.size() != header.size()) {
                    sink.accept(new ImportRows.Bad(row, null, "Has " + fields.size() + " fields; the header has "
                            + header.size() + "."));
                    continue;
                }
                sink.accept(parse(row, columns, fields));
            }
        } catch (final CharacterCodingException exception) {
            throw new ImportRows.UnreadableFileException("The file is not UTF-8 text.");
        }
    }

    private static Map<String, Integer> columns(final List<String> header) {
        final Map<String, Integer> columns = new HashMap<>();
        for (int i = 0; i < header.size(); i++) {
            final String column = header.get(i).strip();
            final String name = i == 0 && column.startsWith("﻿") ? column.substring(1) : column;
            if (!REQUIRED.contains(name) && !OPTIONAL.contains(name)) {
                throw new ImportRows.UnreadableFileException("Unknown column \"" + clip(name)
                        + "\". The columns are " + String.join(", ", all()) + ".");
            }
            if (columns.put(name, i) != null) {
                throw new ImportRows.UnreadableFileException("The column \"" + name + "\" appears twice.");
            }
        }
        for (final String required : REQUIRED) {
            if (!columns.containsKey(required)) {
                throw new ImportRows.UnreadableFileException("The column \"" + required + "\" is missing.");
            }
        }
        return columns;
    }

    private static ImportRows.Parsed parse(final long row, final Map<String, Integer> columns,
            final List<String> fields) {
        final Map<String, String> values = new HashMap<>();
        columns.forEach((name, index) -> values.put(name, fields.get(index).strip()));
        final String text = values.get("timestamp");
        if (text.isEmpty()) {
            return new ImportRows.Bad(row, "timestamp", "Required.");
        }
        final Instant timestamp;
        try {
            timestamp = OffsetDateTime.parse(text).toInstant();
        } catch (final DateTimeParseException exception) {
            return new ImportRows.Bad(row, "timestamp",
                    "Not a date and time with an offset, such as 2026-03-01T12:00:00Z.");
        }
        if (values.get("name").isEmpty()) {
            return new ImportRows.Bad(row, "name", "Required.");
        }
        JsonNode properties = null;
        final String json = values.getOrDefault("properties", "");
        if (!json.isEmpty()) {
            try {
                properties = JSON.readTree(json);
            } catch (final JacksonException exception) {
                return new ImportRows.Bad(row, "properties", "Not JSON.");
            }
            if (!properties.isObject()) {
                return new ImportRows.Bad(row, "properties", "Must be a JSON object.");
            }
        }
        return new ImportRows.Event(row, new EventImports.Row(values.get("name"), nullIfEmpty(values.get("url")),
                nullIfEmpty(values.get("referrer")), timestamp, values.get("visitor_id"),
                nullIfEmpty(values.get("revenue_amount")), nullIfEmpty(values.get("revenue_currency")), properties,
                orEmpty(values.get("country_code")), orEmpty(values.get("region")), orEmpty(values.get("city")),
                orEmpty(values.get("browser")), orEmpty(values.get("browser_version")), orEmpty(values.get("os")),
                orEmpty(values.get("os_version")), orEmpty(values.get("device_type"))));
    }

    private static Set<String> all() {
        final Set<String> all = new LinkedHashSet<>(REQUIRED);
        all.addAll(OPTIONAL);
        return all;
    }

    private static String clip(final String text) {
        return text.length() > 40 ? text.substring(0, 40) + "…" : text;
    }

    private static @Nullable String nullIfEmpty(final @Nullable String value) {
        return value == null || value.isEmpty() ? null : value;
    }

    private static String orEmpty(final @Nullable String value) {
        return value == null ? "" : value;
    }

    /** RFC 4180 records: quoted fields may hold commas, line breaks and doubled quotes. */
    private static final class Records {

        private final Reader reader;

        private int next = -2;

        Records(final Reader reader) {
            this.reader = reader;
        }

        /** The next record's fields, or {@code null} at the end of the file. */
        @Nullable List<String> next() throws IOException {
            int c = read();
            if (c == -1) {
                return null;
            }
            final List<String> fields = new ArrayList<>();
            final StringBuilder field = new StringBuilder();
            int length = 0;
            boolean quoted = false;
            boolean wasQuoted = false;
            while (true) {
                if (++length > MAX_RECORD_CHARS) {
                    throw new ImportRows.UnreadableFileException("A record is longer than " + MAX_RECORD_CHARS
                            + " characters; is a quote not closed?");
                }
                if (quoted) {
                    if (c == -1) {
                        throw new ImportRows.UnreadableFileException("A quoted field is not closed.");
                    }
                    if (c == '"') {
                        final int after = read();
                        if (after == '"') {
                            field.append('"');
                        } else {
                            quoted = false;
                            c = after;
                            continue;
                        }
                    } else {
                        field.append((char) c);
                    }
                } else if (c == ',') {
                    fields.add(field.toString());
                    field.setLength(0);
                    wasQuoted = false;
                } else if (c == '\n' || c == -1) {
                    break;
                } else if (c == '\r') {
                    final int after = read();
                    if (after != '\n' && after != -1) {
                        next = after;
                    }
                    break;
                } else if (c == '"' && field.isEmpty() && !wasQuoted) {
                    quoted = true;
                    wasQuoted = true;
                } else {
                    field.append((char) c);
                }
                c = read();
            }
            fields.add(field.toString());
            return fields;
        }

        private int read() throws IOException {
            if (next != -2) {
                final int c = next;
                next = -2;
                return c;
            }
            return reader.read();
        }
    }
}

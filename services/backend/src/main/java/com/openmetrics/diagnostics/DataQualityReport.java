package com.openmetrics.diagnostics;

import com.openmetrics.diagnostics.DataQualityRepository.Diagnosed;
import com.openmetrics.diagnostics.DataQualityRepository.Stored;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Merges the stored events and the diagnostics of a range into the rows of the data-quality view: one per event name,
 * the names with the most problems (rejected, warned and duplicate events) first, at most {@link #MAX_EVENTS}; the
 * totals over every name; and the diagnostics per outcome and reason code, most first.
 *
 * @param events the event names listed
 * @param totals the counts over every name
 * @param codes the diagnostics per outcome and code
 */
record DataQualityReport(List<Row> events, Counts totals, List<Code> codes) {

    /** The most event names listed. */
    static final int MAX_EVENTS = 500;

    private static final Comparator<Row> ORDER = Comparator
            .comparingLong((Row row) -> row.counts().problems()).reversed()
            .thenComparing(Comparator.comparingLong((Row row) -> row.counts().stored()).reversed())
            .thenComparing(Row::eventName, Comparator.nullsLast(Comparator.naturalOrder()));

    private static final Comparator<Code> CODE_ORDER = Comparator.comparingLong(Code::count).reversed()
            .thenComparing(Code::outcome).thenComparing(Code::code);

    DataQualityReport {
        events = List.copyOf(events);
        Objects.requireNonNull(totals, "totals must not be null");
        codes = List.copyOf(codes);
    }

    /**
     * Builds the report.
     *
     * @param stored the stored events per name
     * @param diagnosed the diagnostics per name, outcome and code
     * @return the report
     */
    static DataQualityReport of(final List<Stored> stored, final List<Diagnosed> diagnosed) {
        final Map<@Nullable String, Counts> byName = new HashMap<>();
        for (final Stored row : stored) {
            byName.merge(row.eventName(), new Counts(row.distinct(), 0, 0, row.duplicates()), Counts::plus);
        }
        final Map<String, Map<String, Long>> byCode = new LinkedHashMap<>();
        for (final Diagnosed row : diagnosed) {
            final boolean rejected = "rejected".equals(row.outcome());
            byName.merge(row.eventName(), new Counts(0, rejected ? 0 : row.count(), rejected ? row.count() : 0, 0),
                    Counts::plus);
            byCode.computeIfAbsent(row.outcome(), outcome -> new HashMap<>()).merge(row.code(), row.count(),
                    Long::sum);
        }
        final List<Row> rows = new ArrayList<>(byName.size());
        Counts totals = Counts.ZERO;
        for (final Map.Entry<@Nullable String, Counts> entry : byName.entrySet()) {
            rows.add(new Row(entry.getKey(), entry.getValue()));
            totals = totals.plus(entry.getValue());
        }
        rows.sort(ORDER);
        final List<Code> codes = new ArrayList<>();
        byCode.forEach((outcome, counts) -> counts.forEach((code, count) -> codes.add(new Code(outcome, code,
                count))));
        codes.sort(CODE_ORDER);
        return new DataQualityReport(rows.subList(0, Math.min(MAX_EVENTS, rows.size())), totals, codes);
    }

    /**
     * Counts of events.
     *
     * @param stored distinct stored events, bots left out
     * @param warned warned events
     * @param rejected rejected events
     * @param duplicates further stored copies, bots left out
     */
    record Counts(long stored, long warned, long rejected, long duplicates) {

        static final Counts ZERO = new Counts(0, 0, 0, 0);

        Counts plus(final Counts other) {
            return new Counts(stored + other.stored, warned + other.warned, rejected + other.rejected,
                    duplicates + other.duplicates);
        }

        long problems() {
            return rejected + warned + duplicates;
        }
    }

    /**
     * One event name's counts.
     *
     * @param eventName the name, or {@code null} for rejected events whose name was not a string
     * @param counts its counts
     */
    record Row(@Nullable String eventName, Counts counts) {
    }

    /**
     * The diagnostics of one outcome and reason code.
     *
     * @param outcome {@code rejected} or {@code warned}
     * @param code the reason code
     * @param count the diagnostics
     */
    record Code(String outcome, String code, long count) {
    }
}

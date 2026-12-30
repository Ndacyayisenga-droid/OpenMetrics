package com.openmetrics.stats;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The SQL that computes sessions from raw events (docs/ARCHITECTURE.md section 6.3), shared by the job that builds
 * {@code sessions} ({@link SessionRollup}) and the queries for days it has not built ({@link StatsQueries}), so both
 * give the same sessions for a day.
 *
 * <p>A session is a sequence of events of one {@code visitor_id} with no gap over {@value #GAP_MINUTES} minutes; it
 * belongs to the local date of its first event. Duplicates of an {@code event_id} count once (the first received
 * copy) and bots are left out. Events of the day before and the day after the dates are read too: a session that
 * started the day before keeps its {@code visitor_id} after midnight (the midnight carry-over) and must not be
 * counted again as one that starts at midnight, and a session of the last date may go on after its midnight.
 *
 * <p>The columns are those of the table {@code sessions}, in its order, with the start date named
 * {@code start_date}. Ties between events with the same timestamp are broken by {@code event_id}, so the result does
 * not depend on the order in which ClickHouse reads the rows.
 */
final class SessionsSql {

    /** The longest gap between two events of a session. */
    static final int GAP_MINUTES = 30;

    /** The columns of {@code sessions}, in order, as this SQL names them. */
    static final String COLUMNS = "start_date, site_id, environment, visitor_id, started_at, ended_at, events,"
            + " pageviews, hostname, entry_page, exit_page, referrer_host, referrer_path, channel, utm_source,"
            + " utm_medium, utm_campaign, utm_term, utm_content, country_code, browser, os, device_type";

    /**
     * The counts of a page that Reports → Engagement shows, in the order of the table {@code pages_daily}: each is a
     * count or a sum, so the counts of several dates add up.
     */
    static final List<String> PAGE_COUNTS = List.of("entries", "bounces", "exits", "pageviews", "timed_pageviews",
            "time_ms", "page_visits", "scrolled_visits", "depth_sum");

    private static final String FIRST = "(timestamp, event_id)";

    private SessionsSql() {
    }

    /**
     * The sessions that started on the given local dates.
     *
     * @param site the site and environment to compute, or {@code null} for every site and environment
     * @param from the first start date
     * @param through the last start date
     * @return the query, with its parameters
     */
    static StatsQueries.Query sessions(final @Nullable SiteEnvironment site, final LocalDate from,
            final LocalDate through) {
        return sessions(site, from, through, Filters.NONE);
    }

    /**
     * The sessions that started on the given local dates and have at least one event that matches the filters.
     *
     * @param site the site and environment to compute, or {@code null} for every site and environment
     * @param from the first start date
     * @param through the last start date
     * @param filters the filters, which one event of a session must match
     * @return the query, with its parameters
     */
    static StatsQueries.Query sessions(final @Nullable SiteEnvironment site, final LocalDate from,
            final LocalDate through, final Filters filters) {
        Objects.requireNonNull(filters, "filters must not be null");
        // The matched column comes before the events' condition in the SQL text, so do its parameters.
        final List<Object> parameters = new ArrayList<>(filters.parameters());
        final String filter = filter(site, from, through, parameters);
        final String sql = "SELECT " + COLUMNS + " FROM (SELECT"
                + " argMin(local_date, " + FIRST + ") AS start_date, site_id, environment, visitor_id,"
                + " min(timestamp) AS started_at, max(timestamp) AS ended_at,"
                + " toUInt32(count()) AS events, toUInt32(countIf(name = 'pageview')) AS pageviews,"
                + " argMin(hostname, " + FIRST + ") AS hostname,"
                + " argMinIf(pathname, " + FIRST + ", name = 'pageview') AS entry_page,"
                + " argMaxIf(pathname, " + FIRST + ", name = 'pageview') AS exit_page,"
                + first("referrer_host") + first("referrer_path") + first("channel") + first("utm_source")
                + first("utm_medium") + first("utm_campaign") + first("utm_term") + first("utm_content")
                + first("country_code") + first("browser") + first("os")
                + " argMin(device_type, " + FIRST + ") AS device_type"
                + (filters.isEmpty() ? "" : ", sum(matches) AS matched")
                // The condition is computed per event first: inside the aggregation its column names would be
                // those of the aggregates above.
                + " FROM (" + (filters.isEmpty() ? sessionEvents(filter)
                        : "SELECT *, toUInt8(" + filters.condition() + ") AS matches FROM (" + sessionEvents(filter)
                                + ")") + ")"
                + " GROUP BY site_id, environment, visitor_id, session)"
                + " WHERE start_date BETWEEN ? AND ?" + (filters.isEmpty() ? "" : " AND matched > 0");
        return new StatsQueries.Query(sql, parameters);
    }

    /**
     * The sessions that started on the given local dates and converted for each goal: one row with a column
     * {@code goal_<i>} per goal, in order, counting the sessions with at least one event that matches the filters and
     * the goal, as {@link #sessions(SiteEnvironment, LocalDate, LocalDate, Filters)} with
     * {@link Filters#withGoal} counts them for one goal. One pass over the events for every goal.
     *
     * @param site the site and environment
     * @param from the first start date
     * @param through the last start date
     * @param filters the filters, which the converting event must match too
     * @param goals the goals' conditions; at least one
     * @return the query, with its parameters
     */
    static StatsQueries.Query goalVisits(final SiteEnvironment site, final LocalDate from, final LocalDate through,
            final Filters filters, final List<Filters.Condition> goals) {
        Objects.requireNonNull(site, "site must not be null");
        Objects.requireNonNull(filters, "filters must not be null");
        if (goals.isEmpty()) {
            throw new IllegalArgumentException("at least one goal");
        }
        // The flags come before the events' condition in the SQL text, so do their parameters.
        final List<Object> parameters = new ArrayList<>();
        final List<String> flags = new ArrayList<>();
        final List<String> sums = new ArrayList<>();
        final List<String> counts = new ArrayList<>();
        for (int i = 0; i < goals.size(); i++) {
            final Filters converting = filters.withGoal(goals.get(i));
            flags.add("toUInt8(" + converting.condition() + ") AS goal_match_" + i);
            parameters.addAll(converting.parameters());
            sums.add("sum(goal_match_" + i + ") AS goal_events_" + i);
            counts.add("countIf(goal_events_" + i + " > 0) AS goal_" + i);
        }
        final String filter = filter(site, from, through, parameters);
        final String sql = "SELECT " + String.join(", ", counts) + " FROM (SELECT"
                + " argMin(local_date, " + FIRST + ") AS start_date, " + String.join(", ", sums)
                + " FROM (SELECT *, " + String.join(", ", flags) + " FROM (" + sessionEvents(filter) + "))"
                + " GROUP BY site_id, environment, visitor_id, session)"
                + " WHERE start_date BETWEEN ? AND ?";
        return new StatsQueries.Query(sql, parameters);
    }

    /**
     * The pageviews of the sessions that started on the given local dates, one row each: {@code start_date} of its
     * session, {@code site_id}, {@code environment}, {@code page} (the pathname), {@code entry} and {@code exit} (1 for the first and the last pageview of
     * the session, else 0), {@code bounce} (1 for the entry of a session whose only event is this pageview) and
     * {@code time_to_next}, the milliseconds to the next pageview of the session, {@code NULL} for its last pageview.
     * {@code page_visit} is 1 for the first pageview of its page in the session, and {@code scroll_depth} the deepest
     * {@code depth} of the session's {@code scroll_depth} events on that page, 0 without one.
     *
     * @param site the site and environment, or {@code null} for every site and environment
     * @param from the first start date
     * @param through the last start date
     * @param filters the filters; with any, only the pageviews of sessions with an event that matches them
     * @return the query, with its parameters
     */
    static StatsQueries.Query pageviews(final @Nullable SiteEnvironment site, final LocalDate from,
            final LocalDate through, final Filters filters) {
        Objects.requireNonNull(filters, "filters must not be null");
        final List<Object> parameters = new ArrayList<>(filters.parameters());
        final String filter = filter(site, from, through, parameters);
        final String sql = "SELECT start_date, site_id, environment, pathname AS page, toUInt8(position = 1) AS entry,"
                + " toUInt8(position = visit_pageviews) AS exit, toUInt8(position = 1 AND visit_events = 1) AS bounce,"
                + " dateDiff('millisecond', timestamp, next_at) AS time_to_next,"
                + " toUInt8(page_position = 1) AS page_visit, page_depth AS scroll_depth"
                + " FROM (SELECT start_date, site_id, environment, visit_events, pathname, timestamp, page_depth,"
                + " row_number() OVER visit AS position, count() OVER visit AS visit_pageviews,"
                + " leadInFrame(toNullable(timestamp)) OVER visit AS next_at, row_number() OVER page AS page_position"
                + " FROM (SELECT site_id, environment, visitor_id, session, event_id, name, pathname, timestamp,"
                + " argMin(local_date, " + FIRST + ") OVER whole AS start_date, count() OVER whole AS visit_events,"
                + " max(scroll_depth) OVER (PARTITION BY site_id, environment, visitor_id, session, pathname)"
                + " AS page_depth"
                + (filters.isEmpty() ? "" : ", countIf(" + filters.condition() + ") OVER whole AS matched")
                + " FROM (" + sessionEvents(filter) + ")"
                + " WINDOW whole AS (PARTITION BY site_id, environment, visitor_id, session))"
                + " WHERE name = 'pageview'" + (filters.isEmpty() ? "" : " AND matched > 0")
                + " WINDOW visit AS (PARTITION BY site_id, environment, visitor_id, session ORDER BY timestamp, event_id"
                + " ROWS BETWEEN UNBOUNDED PRECEDING AND UNBOUNDED FOLLOWING),"
                + " page AS (PARTITION BY site_id, environment, visitor_id, session, pathname"
                + " ORDER BY timestamp, event_id))"
                + " WHERE start_date BETWEEN ? AND ?";
        return new StatsQueries.Query(sql, parameters);
    }

    /**
     * The aggregates of {@link #PAGE_COUNTS} over rows of {@link #pageviews}, in that order, each named with the
     * prefix and its name.
     *
     * @param prefix the prefix of the names, for example {@code ""}
     * @return the select expressions, comma separated
     */
    static String pageCounts(final String prefix) {
        Objects.requireNonNull(prefix, "prefix must not be null");
        return "sum(entry) AS " + prefix + "entries, sum(bounce) AS " + prefix + "bounces, sum(exit) AS " + prefix
                + "exits, count() AS " + prefix + "pageviews, count(time_to_next) AS " + prefix + "timed_pageviews,"
                + " sumIf(assumeNotNull(time_to_next), time_to_next IS NOT NULL) AS " + prefix + "time_ms,"
                + " sum(page_visit) AS " + prefix + "page_visits,"
                + " countIf(page_visit = 1 AND scroll_depth > 0) AS " + prefix + "scrolled_visits,"
                + " sumIf(scroll_depth, page_visit = 1) AS " + prefix + "depth_sum";
    }

    /**
     * The funnel of the sessions that started on the given local dates: one row per {@code level}, the number of
     * steps a session reached (0 to the number of steps), with the {@code visits} that reached it and no further.
     *
     * <p>A session's events are walked in order (timestamp, then {@code event_id}); an event that meets the condition
     * of the next step moves the session to it. So the steps are completed in order by different events, each later
     * than the one before, and other events may come in between. ClickHouse's {@code windowFunnel} is not used: for
     * an event that meets the conditions of two consecutive steps it starts the funnel again before it checks the
     * later step, so a repeated step (two pageviews of {@code /}) or overlapping ones ({@code /blog/*}, then
     * {@code /blog/post}) would never be reached.
     *
     * @param site the site and environment
     * @param from the first start date
     * @param through the last start date
     * @param steps the steps' conditions, in order; at most 16
     * @param filters the filters, which every event that completes a step must also match
     * @return the query, with its parameters
     */
    static StatsQueries.Query funnel(final SiteEnvironment site, final LocalDate from, final LocalDate through,
            final List<Filters.Condition> steps, final Filters filters) {
        Objects.requireNonNull(site, "site must not be null");
        Objects.requireNonNull(filters, "filters must not be null");
        if (steps.isEmpty() || steps.size() > 16) {
            throw new IllegalArgumentException("a funnel has 1 to 16 steps");
        }
        // Bit i of an event's mask says whether it meets the condition of step i.
        final List<Object> parameters = new ArrayList<>();
        final List<String> bits = new ArrayList<>();
        for (int i = 0; i < steps.size(); i++) {
            final Filters.Condition step = steps.get(i);
            bits.add("bitShiftLeft(toUInt16((" + step.sql() + ")" + (filters.isEmpty() ? "" : " AND matches = 1")
                    + "), " + i + ")");
            parameters.addAll(step.parameters());
        }
        // The steps' masks come before the events' conditions in the SQL text, so do their parameters.
        parameters.addAll(filters.parameters());
        final String filter = filter(site, from, through, parameters);
        final String sql = "SELECT level, count() AS visits FROM (SELECT"
                + " argMin(local_date, " + FIRST + ") AS start_date,"
                + " arrayFold((reached, mask) -> if(reached < " + steps.size() + " AND bitTest(mask, reached),"
                + " toUInt16(reached + 1), reached),"
                + " arrayMap(event -> event.3, arraySort(groupArray((timestamp, event_id, mask)))), toUInt16(0))"
                + " AS level"
                + " FROM (SELECT site_id, environment, visitor_id, session, local_date, timestamp, event_id, toUInt16("
                + String.join(" + ", bits) + ") AS mask"
                + " FROM (" + (filters.isEmpty() ? sessionEvents(filter)
                        : "SELECT *, toUInt8(" + filters.condition() + ") AS matches FROM (" + sessionEvents(filter)
                                + ")") + "))"
                + " GROUP BY site_id, environment, visitor_id, session)"
                + " WHERE start_date BETWEEN ? AND ? GROUP BY level";
        return new StatsQueries.Query(sql, parameters);
    }

    /**
     * The condition on {@code events} for sessions starting from {@code from} through {@code through}: the day before
     * and the day after are read too. Adds its parameters, then those of the start dates, which the caller's
     * {@code start_date BETWEEN ? AND ?} uses.
     */
    private static String filter(final @Nullable SiteEnvironment site, final LocalDate from, final LocalDate through,
            final List<Object> parameters) {
        Objects.requireNonNull(from, "from must not be null");
        Objects.requireNonNull(through, "through must not be null");
        final StringBuilder filter = new StringBuilder();
        if (site != null) {
            filter.append("site_id = ? AND environment = ? AND ");
            parameters.add(site.siteId().toString());
            parameters.add(site.environment());
        }
        filter.append("local_date BETWEEN ? AND ? AND NOT is_bot");
        parameters.add(from.minusDays(1).toString());
        parameters.add(through.plusDays(1).toString());
        parameters.add(from.toString());
        parameters.add(through.toString());
        return filter.toString();
    }

    /**
     * The events matching {@code filter}, duplicates removed (the first received copy of an {@code event_id}), each
     * with {@code session}: the number of its visitor's session, which goes up after every gap over
     * {@value #GAP_MINUTES} minutes.
     */
    private static String sessionEvents(final String filter) {
        return "SELECT *, sum(new_session) OVER (PARTITION BY site_id, environment, visitor_id"
                + " ORDER BY timestamp, event_id ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW) AS session"
                + " FROM (SELECT *, if(dateDiff('millisecond', lagInFrame(timestamp) OVER (PARTITION BY site_id,"
                + " environment, visitor_id ORDER BY timestamp, event_id ROWS BETWEEN UNBOUNDED PRECEDING AND"
                + " CURRENT ROW), timestamp) > " + GAP_MINUTES * 60_000 + ", 1, 0) AS new_session"
                + " FROM (SELECT site_id, environment, local_date, timestamp, event_id, name, visitor_id, hostname,"
                + " pathname, referrer_host, referrer_path, channel, utm_source, utm_medium, utm_campaign, utm_term,"
                + " utm_content, country_code, region, city, browser, os, device_type, revenue_amount,"
                + " if(name = 'scroll_depth', least(greatest(props_number['depth'], 0), 100), 0) AS scroll_depth"
                + " FROM events"
                + " WHERE " + filter
                + " ORDER BY site_id, environment, event_id, received_at LIMIT 1 BY site_id, environment, event_id))";
    }

    private static String first(final String column) {
        return " argMin(" + column + ", " + FIRST + ") AS " + column + ",";
    }

    /**
     * One site's environment.
     *
     * @param siteId the site
     * @param environment the environment's name
     */
    record SiteEnvironment(UUID siteId, String environment) {

        SiteEnvironment {
            Objects.requireNonNull(siteId, "siteId must not be null");
            Objects.requireNonNull(environment, "environment must not be null");
        }
    }
}

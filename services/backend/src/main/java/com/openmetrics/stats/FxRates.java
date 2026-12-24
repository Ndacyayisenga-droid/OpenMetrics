package com.openmetrics.stats;

import com.openmetrics.ClickHouse;
import com.openmetrics.Jobs;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Loads the European Central Bank's euro reference rates into the ClickHouse table {@code fx_rates}
 * (docs/ARCHITECTURE.md section 8.5) as the job {@value #JOB} ({@link Jobs}: one instance at a time), every
 * {@code openmetrics.stats.fx-rates.interval}, first one {@code openmetrics.stats.fx-rates.initial-delay} after start.
 *
 * <p>Each run loads the file of the last 90 days ({@value #RECENT}); when the table has no rate from the last
 * {@value #HISTORY_AFTER_DAYS} days (a new installation, or a job that did not run for months) it loads the whole
 * history ({@value #HISTORY}) instead. Rates loaded again replace the earlier ones, so runs can repeat. The ECB
 * publishes the rates of a working day at around 16:00 CET; reports of the days in between use the last earlier rate.
 *
 * <p>The files are only trusted as far as checked: an XML parser without DTDs or external entities, ISO 4217 codes,
 * positive rates with at most 6 decimal places once rounded, and at most {@value #MAX_BYTES} bytes. A file that fails a
 * check loads nothing; the run fails and is logged as an error.
 */
@Component
@OnlyInRoles(Role.WORKER)
public class FxRates {

    static final String JOB = "fx-rates";

    /** The ECB's file of the last 90 days. */
    static final String RECENT = "eurofxref-hist-90d.xml";

    /** The ECB's file of every day since 1999. */
    static final String HISTORY = "eurofxref-hist.xml";

    static final int HISTORY_AFTER_DAYS = 80;

    static final int MAX_BYTES = 32 * 1024 * 1024;

    private static final int BATCH = 10_000;

    private static final Pattern CURRENCY = Pattern.compile("^[A-Z]{3}$");

    /** The largest rate {@code Decimal(18, 6)} holds. */
    private static final BigDecimal MAX_RATE = new BigDecimal("999999999999.999999");

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
            .withZone(ZoneOffset.UTC);

    private static final Logger LOG = LoggerFactory.getLogger(FxRates.class);

    /**
     * One reference rate.
     *
     * @param date the ECB's reference date
     * @param currency the ISO 4217 code; never EUR
     * @param rate units of the currency per euro, with 6 decimal places
     */
    record Rate(LocalDate date, String currency, BigDecimal rate) {

        Rate {
            Objects.requireNonNull(date, "date must not be null");
            Objects.requireNonNull(currency, "currency must not be null");
            Objects.requireNonNull(rate, "rate must not be null");
        }
    }

    private final JdbcTemplate clickHouse;

    private final FxRatesProperties properties;

    private final Jobs jobs;

    private final HttpClient http;

    private final Clock clock;

    @Autowired
    FxRates(@ClickHouse final DataSource clickHouse, final FxRatesProperties properties, final Jobs jobs) {
        this(clickHouse, properties, jobs, Clock.systemUTC());
    }

    FxRates(final DataSource clickHouse, final FxRatesProperties properties, final Jobs jobs, final Clock clock) {
        this.clickHouse = new JdbcTemplate(Objects.requireNonNull(clickHouse, "clickHouse must not be null"));
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.jobs = Objects.requireNonNull(jobs, "jobs must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }

    @Scheduled(fixedDelayString = "${openmetrics.stats.fx-rates.interval:6h}",
            initialDelayString = "${openmetrics.stats.fx-rates.initial-delay:1m}")
    void run() {
        jobs.run(JOB, Duration.ofMinutes(30), this::load);
    }

    /** Loads the recent rates, or the whole history if the table has no recent ones; {@link #run} calls it. */
    void load() {
        final LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        final @Nullable LocalDate latest = clickHouse.queryForObject(
                "SELECT if(count() = 0, NULL, max(date)) FROM fx_rates", LocalDate.class);
        final String file = latest == null || latest.isBefore(today.minusDays(HISTORY_AFTER_DAYS)) ? HISTORY : RECENT;
        final List<Rate> rates = parse(new ByteArrayInputStream(download(file)));
        insert(rates, clock.instant());
        LOG.info("Loaded {} euro reference rates from {} ({} to {})", rates.size(), file,
                rates.stream().map(Rate::date).min(LocalDate::compareTo).orElseThrow(),
                rates.stream().map(Rate::date).max(LocalDate::compareTo).orElseThrow());
    }

    private byte[] download(final String file) {
        final HttpRequest request = HttpRequest.newBuilder(properties.url().resolve(file))
                .timeout(properties.timeout()).GET().build();
        try {
            final HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body()) {
                if (response.statusCode() != 200) {
                    throw new IllegalStateException("The reference rates " + file + " answered " + response.statusCode());
                }
                final byte[] bytes = body.readNBytes(MAX_BYTES + 1);
                if (bytes.length > MAX_BYTES) {
                    throw new IllegalStateException("The reference rates " + file + " are larger than " + MAX_BYTES
                            + " bytes");
                }
                return bytes;
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException("The reference rates " + file + " could not be downloaded", exception);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while downloading the reference rates", exception);
        }
    }

    /**
     * Reads the rates of an ECB file: {@code Cube} elements with a {@code time} hold {@code Cube} elements with a
     * {@code currency} and a {@code rate}.
     *
     * @param xml the file
     * @return the rates, in the file's order
     * @throws IllegalArgumentException if the file is not well-formed, holds an invalid date, currency or rate, or
     *     holds no rate
     */
    static List<Rate> parse(final InputStream xml) {
        final XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        final List<Rate> rates = new ArrayList<>();
        try {
            final XMLStreamReader reader = factory.createXMLStreamReader(xml);
            try {
                @Nullable LocalDate date = null;
                while (reader.hasNext()) {
                    if (reader.next() != XMLStreamConstants.START_ELEMENT || !"Cube".equals(reader.getLocalName())) {
                        continue;
                    }
                    final @Nullable String time = reader.getAttributeValue(null, "time");
                    final @Nullable String currency = reader.getAttributeValue(null, "currency");
                    final @Nullable String rate = reader.getAttributeValue(null, "rate");
                    if (time != null) {
                        date = LocalDate.parse(time);
                    } else if (currency != null && rate != null) {
                        if (date == null) {
                            throw new IllegalArgumentException("A rate outside a day: " + currency);
                        }
                        rates.add(new Rate(date, validCurrency(currency), validRate(rate)));
                    }
                }
            } finally {
                reader.close();
            }
        } catch (final XMLStreamException | DateTimeParseException exception) {
            throw new IllegalArgumentException("Not a file of reference rates", exception);
        }
        if (rates.isEmpty()) {
            throw new IllegalArgumentException("The file holds no reference rates");
        }
        return List.copyOf(rates);
    }

    private static String validCurrency(final String currency) {
        if (!CURRENCY.matcher(currency).matches() || "EUR".equals(currency)) {
            throw new IllegalArgumentException("Not a currency of the reference rates: " + currency);
        }
        return currency;
    }

    private static BigDecimal validRate(final String text) {
        final BigDecimal rate;
        try {
            rate = new BigDecimal(text).setScale(6, RoundingMode.HALF_EVEN);
        } catch (final NumberFormatException exception) {
            throw new IllegalArgumentException("Not a rate: " + text, exception);
        }
        if (rate.signum() <= 0 || rate.compareTo(MAX_RATE) > 0) {
            throw new IllegalArgumentException("Not a rate: " + text);
        }
        return rate;
    }

    /** Inserts the rates, all with the same {@code loaded_at}. */
    void insert(final List<Rate> rates, final Instant loadedAt) {
        final String loaded = TIMESTAMP.format(loadedAt);
        for (int start = 0; start < rates.size(); start += BATCH) {
            clickHouse.batchUpdate("INSERT INTO fx_rates (date, currency, rate, loaded_at) VALUES (?, ?, ?, ?)",
                    rates.subList(start, Math.min(rates.size(), start + BATCH)).stream()
                            .map(rate -> new Object[] {rate.date().toString(), rate.currency(), rate.rate(), loaded})
                            .toList());
        }
    }
}

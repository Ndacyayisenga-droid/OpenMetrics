package com.openmetrics.diagnostics;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Problems;
import com.openmetrics.Role;
import com.openmetrics.api.DataQualityApi;
import com.openmetrics.api.model.DataQuality;
import com.openmetrics.api.model.DataQualityCode;
import com.openmetrics.api.model.DataQualityCounts;
import com.openmetrics.api.model.DataQualityDay;
import com.openmetrics.api.model.DataQualityEvent;
import com.openmetrics.api.model.DiagnosticOutcome;
import com.openmetrics.api.model.TrafficSpike;
import com.openmetrics.api.model.TrafficSpikes;
import com.openmetrics.diagnostics.DiagnosticsController.EnvironmentNotFoundException;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.sites.SiteAccess;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Data quality endpoints of the contract ({@link DataQualityApi}): an environment's stored, warned, rejected and
 * duplicate events per event name over the last UTC days, and the usage ledger's metered rows of those days; and the
 * local dates with far more traffic than normal ({@link TrafficSpikeRule}). A site the user may not read, or an
 * environment it does not have, is {@code 404}.
 *
 * <p>Diagnostics count from the start of the range, but never from more than {@link DiagnosticsRepository#RETENTION}
 * ago, like {@code listDiagnostics}: on the first day of a 14-day range only part of the day's diagnostics remain.
 */
@RestController
@OnlyInRoles(Role.APP)
class DataQualityController implements DataQualityApi {

    /** The environment when the request names none. */
    private static final String DEFAULT_ENVIRONMENT = "production";

    private final UserProfiles userProfiles;

    private final SiteAccess siteAccess;

    private final DataQualityRepository repository;

    private final Clock clock;

    DataQualityController(final UserProfiles userProfiles, final SiteAccess siteAccess,
            final DataQualityRepository repository, final Clock clock) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.siteAccess = Objects.requireNonNull(siteAccess, "siteAccess must not be null");
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public ResponseEntity<DataQuality> getDataQuality(final UUID siteId, final @Nullable String environment,
            final Integer days) {
        final ReadableSite site = siteAccess.readable(userProfiles.current().id(), siteId);
        final String name = environment == null ? DEFAULT_ENVIRONMENT : environment;
        if (!DEFAULT_ENVIRONMENT.equals(name) && !siteAccess.hasEnvironment(site, name)) {
            throw new EnvironmentNotFoundException();
        }
        final Instant now = clock.instant();
        final LocalDate today = now.atZone(ZoneOffset.UTC).toLocalDate();
        final LocalDate from = today.minusDays(days - 1L);
        final Instant start = DataQualityRepository.startOf(from);
        final Instant retained = now.minus(DiagnosticsRepository.RETENTION);
        final DataQualityReport report = DataQualityReport.of(repository.stored(siteId, name, from),
                repository.diagnosed(siteId, name, start.isAfter(retained) ? start : retained));
        return ResponseEntity.ok(new DataQuality(name, from, today, counts(report.totals()),
                report.events().stream().map(row -> new DataQualityEvent(row.eventName(), row.counts().stored(),
                        row.counts().warned(), row.counts().rejected(), row.counts().duplicates())).toList(),
                report.codes().stream().map(code -> new DataQualityCode(DiagnosticOutcome.fromValue(code.outcome()),
                        code.code(), code.count())).toList(),
                repository.metered(siteId, name, from, today).stream().map(row -> new DataQualityDay(row.day(),
                        row.billable(), row.duplicates(), row.rejected())).toList()));
    }

    @Override
    public ResponseEntity<TrafficSpikes> listTrafficSpikes(final UUID siteId, final @Nullable String environment,
            final Integer days) {
        final ReadableSite site = siteAccess.readable(userProfiles.current().id(), siteId);
        final String name = environment == null ? DEFAULT_ENVIRONMENT : environment;
        if (!DEFAULT_ENVIRONMENT.equals(name) && !siteAccess.hasEnvironment(site, name)) {
            throw new EnvironmentNotFoundException();
        }
        final ZoneId zone = ZoneId.of(site.timezone());
        final LocalDate today = clock.instant().atZone(zone).toLocalDate();
        final LocalDate from = today.minusDays(days - 1L);
        final Map<LocalDate, Long> events = new HashMap<>();
        final Map<LocalDate, DataQualityRepository.Hourly> peaks = new HashMap<>();
        for (final DataQualityRepository.Hourly hour : repository.hourly(siteId, name, zone.getId(),
                from.minusDays(TrafficSpikeRule.BASELINE_DAYS))) {
            events.merge(hour.day(), hour.events(), Long::sum);
            peaks.merge(hour.day(), hour, (peak, other) -> other.events() > peak.events()
                    || other.events() == peak.events() && other.hour() < peak.hour() ? other : peak);
        }
        final List<TrafficSpike> spikes = new ArrayList<>();
        for (LocalDate day = from; !day.isAfter(today); day = day.plusDays(1)) {
            final long count = events.getOrDefault(day, 0L);
            final Optional<Long> expected = TrafficSpikeRule.expected(day, events);
            if (expected.isPresent() && TrafficSpikeRule.isSpike(count, expected.get())) {
                final DataQualityRepository.Hourly peak = peaks.get(day);
                spikes.add(new TrafficSpike(day, count, expected.get(),
                        Math.round(count * 10.0 / expected.get()) / 10.0, peak.hour(), peak.events()));
            }
        }
        return ResponseEntity.ok(new TrafficSpikes(name, zone.getId(), from, today, spikes));
    }

    @ExceptionHandler(EnvironmentNotFoundException.class)
    ResponseEntity<ProblemDetail> environmentNotFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.of(HttpStatus.NOT_FOUND, "not_found", "Resource not found",
                        "The site has no environment with this name."));
    }

    private static DataQualityCounts counts(final DataQualityReport.Counts counts) {
        return new DataQualityCounts(counts.stored(), counts.warned(), counts.rejected(), counts.duplicates());
    }
}

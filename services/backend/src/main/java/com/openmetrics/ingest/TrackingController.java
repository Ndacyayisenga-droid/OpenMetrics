package com.openmetrics.ingest;

import com.openmetrics.Problems;
import com.openmetrics.keys.ApiKeyAuthenticator;
import com.openmetrics.keys.ApiKeyRefusedException;
import com.openmetrics.keys.ApiKeyScope;
import com.openmetrics.keys.AuthenticatedApiKey;
import com.openmetrics.keys.IdentifiedApiKey;
import com.openmetrics.sites.trackingkeys.PersonalDataGuard;
import com.openmetrics.sites.trackingkeys.ResolvedTrackingKey;
import com.openmetrics.usage.quotas.QuotaLookup;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.json.JsonMapper;

/**
 * The tracking endpoint {@code POST /t/v1/events} (docs/ARCHITECTURE.md sections 5.4 and 7, contracts/
 * tracking-protocol.schema.json). Runs in the roles {@code all} and {@code ingest}.
 *
 * <p>Checks the request as a whole, cheapest first, and answers every refusal with problem details and a request
 * code from contracts/reason-codes.yaml: too many requests from the client ({@code 429 rate_limited}; the client
 * address comes from {@link ClientAddresses}), a full bulkhead ({@code 503 service_unavailable}), no tracking key
 * ({@code 401 missing_key}), the content type ({@code 415}), a key that does not work ({@code 401 invalid_key};
 * resolved through the {@link TrackingKeyCache}, {@code 503 service_unavailable} if that fails), a site whose event
 * collection staff suspended ({@code 403 ingest_suspended}), too many requests
 * for the key ({@code 429 rate_limited}; both limits from the {@link RateLimiter}, answered with {@code Retry-After}
 * and {@code RateLimit-*} headers), an {@code Origin}
 * or {@code Referer} that is not an allowed hostname of the key's site ({@code 403 origin_not_allowed}), the body
 * size ({@code 413 payload_too_large}, before parsing), JSON ({@code 400 invalid_json}) and
 * the envelope ({@code 400 invalid_request}, {@code 413 batch_too_large}). Then each event is checked on its own
 * ({@link EventValidator}, the hostname of its {@code url}: {@code hostname_not_allowed}, then the site's
 * personal-data guard ({@link PersonalData}: the warning {@code personal_data_suspected}, or
 * {@code personal_data_blocked}), then its schema through
 * the {@link SchemaValidation} in the environment's validation mode: {@code schema_violation}, {@code unknown_event},
 * then the site's limits of the {@link ObservedProperties} catalogue: {@code event_name_limit},
 * {@code property_limit_site}). Events stored
 * within the last minutes ({@link RecentEvents}) are acknowledged again without being stored; the others are enriched
 * ({@link EventEnricher}) and stored by the {@link EventWriter} with the site and environment of the key. The answer
 * is {@code 202} with {@code accepted}, the {@code rejected} events by index with their reason codes, and
 * {@code warnings}, sent only once the events are stored. The rejected and warned events are also recorded for the
 * Diagnostics API ({@link DiagnosticsWriter}, best effort). If no event is valid, nothing is written and the answer is
 * {@code 422 events_rejected} with the same list. If salts, the catalogue or ClickHouse fail, nothing is acknowledged
 * and the answer is {@code 503 service_unavailable} with {@code Retry-After}.
 *
 * <p>A request without {@code Origin} and {@code Referer}, or with {@code Origin: null} and no {@code Referer} (a
 * beacon from a page with {@code Referrer-Policy: no-referrer}), has nothing to compare: only its events' URLs are
 * checked. These headers stop casual misuse from other websites; scripts can forge them (section 7.7).
 *
 * <p><b>Server requests</b> (Phase 3, T5) carry a secret API key with the scope {@code events:write} in
 * {@code Authorization: Bearer}, checked by the {@link ApiKeyAuthenticator}, and still the site's tracking key, which
 * chooses the site and environment and must belong to the API key's organization ({@code 401 invalid_key}
 * otherwise; {@code 403 insufficient_scope} without the scope). The API key's rate limit replaces the limits per
 * client and per tracking key, so a busy server is not limited like one browser; a client whose limit is used up is
 * still refused before its API key is checked, and a refused API key counts against it. Server requests skip the
 * {@code Origin} and hostname checks, may be up to {@link IngestProperties#serverBodyMaxSize()}, and their events
 * keep their {@code timestamp} and are enriched from their {@code context} ({@link EventEnricher#enrichServer}).
 * Browsers cannot send the header to another origin: CORS does not allow it.
 *
 * <p><b>First-party proxies</b> (Phase 3, T8): a site may load the script and send its events through its own
 * domain, a proxy that forwards to ingest. Ingest then sees the proxy's address for every visitor. A proxy that sends
 * a secret API key with the scope {@code events:write} in {@link #PROXY_KEY_HEADER} (and no bearer credentials) is
 * trusted to name the visitor in {@code X-OM-Client-IP}: the client is then that address
 * ({@link ClientAddresses#forwarded}), for the limit per client and enrichment. The key is checked through the
 * {@link ProxyKeyCache}, without the API key's rate limit; an unknown key is answered {@code 401 invalid_key} and
 * counts against the proxy's own client limit, a key without the scope {@code 403 insufficient_scope}, and a key of
 * another organization than the tracking key's site {@code 401 invalid_key}. Otherwise the request is a browser
 * request in every way: the limit per tracking key, the {@code Origin} and hostname checks, the browser body size.
 * The proxy's own client limit is checked first only once invalid keys used it up. A proxy without the header still
 * works, but its visitors share one address.
 */
@RestController
class TrackingController {

    private static final Logger LOG = LoggerFactory.getLogger(TrackingController.class);

    /** The path of the endpoint. */
    static final String PATH = "/t/v1/events";

    /** Every path of the Tracking API. */
    static final String PATH_PATTERN = "/t/v1/**";

    /** The header in which a first-party proxy sends its secret API key. */
    static final String PROXY_KEY_HEADER = "X-OM-Proxy-Key";

    /** The Do-Not-Track header a browser sends when the visitor turned it on: {@code DNT: 1}. */
    static final String DNT_HEADER = "DNT";

    /** The Global Privacy Control header a browser sends when the visitor turned it on: {@code Sec-GPC: 1}. */
    static final String GPC_HEADER = "Sec-GPC";

    /** Requests allowed per window (contracts/openapi.yaml, {@code RateLimit-Limit}). */
    static final String RATE_LIMIT_LIMIT = "RateLimit-Limit";

    /** Requests left in the current window. */
    static final String RATE_LIMIT_REMAINING = "RateLimit-Remaining";

    /** Seconds until the window ends. */
    static final String RATE_LIMIT_RESET = "RateLimit-Reset";

    /** At most this many events per request (tracking protocol, {@code batch_max_events}). */
    static final int MAX_EVENTS = 100;

    private final EventWriter writer;

    private final TrackingKeyCache keys;

    private final RateLimiter limits;

    private final ClientAddresses clients;

    private final EventEnricher enricher;

    private final RecentEvents recent;

    private final ObservedProperties catalogue;

    private final SchemaValidation schemas;

    private final DiagnosticsWriter diagnostics;

    private final IngestCounts counts;

    /** Reads numbers as exact decimals, so ranges and decimal places are checked on the JSON text. */
    private final ObjectReader json;

    private final IngestProperties properties;

    private final ApiKeyAuthenticator apiKeys;

    private final ProxyKeyCache proxyKeys;

    private final Semaphore bulkhead;

    private final Clock clock;

    private final QuotaLookup quotas;

    TrackingController(final EventWriter writer, final TrackingKeyCache keys, final RateLimiter limits,
            final ClientAddresses clients, final EventEnricher enricher, final RecentEvents recent,
            final ObservedProperties catalogue, final SchemaValidation schemas, final DiagnosticsWriter diagnostics,
            final IngestCounts counts, final JsonMapper json,
            final IngestProperties properties, final ApiKeyAuthenticator apiKeys, final ProxyKeyCache proxyKeys,
            final Clock clock, final QuotaLookup quotas) {
        this.quotas = Objects.requireNonNull(quotas, "quotas must not be null");
        this.writer = Objects.requireNonNull(writer, "writer must not be null");
        this.keys = Objects.requireNonNull(keys, "keys must not be null");
        this.limits = Objects.requireNonNull(limits, "limits must not be null");
        this.clients = Objects.requireNonNull(clients, "clients must not be null");
        this.enricher = Objects.requireNonNull(enricher, "enricher must not be null");
        this.recent = Objects.requireNonNull(recent, "recent must not be null");
        this.catalogue = Objects.requireNonNull(catalogue, "catalogue must not be null");
        this.schemas = Objects.requireNonNull(schemas, "schemas must not be null");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics must not be null");
        this.counts = Objects.requireNonNull(counts, "counts must not be null");
        this.json = EventValidator.reader(Objects.requireNonNull(json, "json must not be null"));
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.apiKeys = Objects.requireNonNull(apiKeys, "apiKeys must not be null");
        this.proxyKeys = Objects.requireNonNull(proxyKeys, "proxyKeys must not be null");
        this.bulkhead = new Semaphore(properties.maxConcurrentRequests());
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @PostMapping(PATH)
    ResponseEntity<?> events(
            final HttpServletRequest request,
            @RequestParam(name = "key", required = false) final @Nullable String queryKey,
            @RequestHeader(name = IngestSecurityConfiguration.KEY_HEADER, required = false)
            final @Nullable String headerKey) throws IOException {
        // Before the bulkhead, so that one client cannot take every slot.
        final InetAddress client = clients.of(request);
        final @Nullable String bearer = bearer(request);
        // A proxy's own address carries every visitor of the site: its visitors are limited one by one instead.
        final @Nullable String proxyKey = bearer == null ? request.getHeader(PROXY_KEY_HEADER) : null;
        if (bearer == null && proxyKey == null || limits.clientExhausted(client)) {
            final RateLimiter.Decision clientLimit = limits.client(client);
            if (!clientLimit.allowed()) {
                return rateLimited(clientLimit, "Too many tracking requests from this client.");
            }
        }
        if (!bulkhead.tryAcquire()) {
            return problem(HttpStatus.SERVICE_UNAVAILABLE, "service_unavailable", "Service temporarily unavailable",
                    "Too many tracking requests are being handled. Retry after the Retry-After header.");
        }
        try {
            return handle(request, isBlank(queryKey) ? headerKey : queryKey, bearer, proxyKey, client);
        } catch (final DataAccessException exception) {
            // Salts, the catalogue or ClickHouse: nothing of the request is acknowledged (section 7.3).
            LOG.warn("Tracking events cannot be stored", exception);
            return problem(HttpStatus.SERVICE_UNAVAILABLE, "service_unavailable", "Service temporarily unavailable",
                    "The events could not be stored. Retry after the Retry-After header.");
        } finally {
            bulkhead.release();
        }
    }

    private ResponseEntity<?> handle(final HttpServletRequest request, final @Nullable String key,
            final @Nullable String bearer, final @Nullable String proxyKey, final InetAddress connection)
            throws IOException {
        final Instant receivedAt = clock.instant();
        final boolean server = bearer != null;
        if (isBlank(key)) {
            return problem(HttpStatus.UNAUTHORIZED, "missing_key", "Tracking key is missing", server
                    ? "Send the site's tracking key in the key query parameter or the X-OM-Key header with the API "
                            + "key: it chooses the site and environment."
                    : "Send the site's tracking key in the key query parameter or the X-OM-Key header.");
        }
        if (!acceptedContentType(request.getContentType())) {
            return problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "unsupported_media_type", "Unsupported content type",
                    "Send the body as application/json or text/plain.");
        }
        InetAddress client = connection;
        @Nullable UUID organizationId = null;
        if (proxyKey != null) {
            final Optional<IdentifiedApiKey> proxy;
            try {
                proxy = proxyKeys.identify(proxyKey.strip());
            } catch (final DataAccessException exception) {
                LOG.warn("Proxy keys cannot be checked", exception);
                return problem(HttpStatus.SERVICE_UNAVAILABLE, "service_unavailable", "Service temporarily unavailable",
                        "The proxy key could not be checked. Retry after the Retry-After header.");
            }
            if (proxy.isEmpty()) {
                limits.client(connection);
                return problem(HttpStatus.UNAUTHORIZED, "invalid_key", "Tracking key is not valid",
                        "The API key in the " + PROXY_KEY_HEADER + " header is unknown or was revoked, or a previous "
                                + "secret whose grace period ended. Use a current key from the API keys page.");
            }
            if (!proxy.get().scopes().contains(ApiKeyScope.EVENTS_WRITE)) {
                return problem(HttpStatus.FORBIDDEN, "insufficient_scope", "API key lacks the required scope",
                        "The API key in the " + PROXY_KEY_HEADER + " header does not have the events:write scope. "
                                + "Create a key with it.");
            }
            organizationId = proxy.get().organizationId();
            client = clients.forwarded(request);
            final RateLimiter.Decision visitorLimit = limits.client(client);
            if (!visitorLimit.allowed()) {
                return rateLimited(visitorLimit, "Too many tracking requests from this client.");
            }
        }
        @Nullable AuthenticatedApiKey apiKey = null;
        if (server) {
            try {
                apiKey = apiKeys.authenticate(bearer, ApiKeyScope.EVENTS_WRITE);
                organizationId = apiKey.organizationId();
            } catch (final ApiKeyRefusedException refused) {
                return refused(refused, client);
            } catch (final DataAccessException exception) {
                LOG.warn("API keys cannot be checked", exception);
                return problem(HttpStatus.SERVICE_UNAVAILABLE, "service_unavailable", "Service temporarily unavailable",
                        "The API key could not be checked. Retry after the Retry-After header.");
            }
        }
        final Optional<ResolvedTrackingKey> resolved;
        try {
            resolved = keys.resolve(key);
        } catch (final DataAccessException exception) {
            LOG.warn("Tracking keys cannot be resolved", exception);
            return problem(HttpStatus.SERVICE_UNAVAILABLE, "service_unavailable", "Service temporarily unavailable",
                    "The tracking key could not be checked. Retry after the Retry-After header.");
        }
        if (resolved.isEmpty()) {
            return problem(HttpStatus.UNAUTHORIZED, "invalid_key", "Tracking key is not valid",
                    "The key is unknown, was rotated or belongs to a deleted site. Copy the current key from the "
                            + "site settings.");
        }
        final ResolvedTrackingKey site = resolved.get();
        if (organizationId != null && !organizationId.equals(site.organizationId())) {
            return problem(HttpStatus.UNAUTHORIZED, "invalid_key", "Tracking key is not valid",
                    "The tracking key belongs to a site of another organization than the API key.");
        }
        if (site.suspended()) {
            return problem(HttpStatus.FORBIDDEN, "ingest_suspended", "Event collection is suspended",
                    "Open Metrics suspended the event collection of this site for abuse. The owners were notified; "
                            + "collection resumes when the suspension is lifted.");
        }
        if (apiKey == null) {
            final RateLimiter.Decision perKey = limits.key(key);
            if (!perKey.allowed()) {
                return rateLimited(perKey, "Too many tracking requests for this tracking key.");
            }
            final @Nullable String origin = origin(request);
            if (origin != null && !Hostnames.isAllowed(origin, site.hostnames())) {
                return problem(HttpStatus.FORBIDDEN, "origin_not_allowed",
                        "Origin is not an allowed hostname of the site",
                        "The Origin or Referer header does not match an allowed hostname of the site. Add the "
                                + "hostname in the site settings.");
            }
        }
        final Optional<Instant> refusedUntil;
        try {
            refusedUntil = quotas.refusedUntil(site.organizationId(), site.environment());
        } catch (final DataAccessException exception) {
            LOG.warn("Quotas cannot be checked", exception);
            return problem(HttpStatus.SERVICE_UNAVAILABLE, "service_unavailable", "Service temporarily unavailable",
                    "The event quota could not be checked. Retry after the Retry-After header.");
        }
        if (refusedUntil.isPresent()) {
            return quotaExceeded(refusedUntil.get(), receivedAt);
        }
        final int maxBytes = (int) (server ? properties.serverBodyMaxSize() : properties.browserBodyMaxSize()).toBytes();
        final byte @Nullable [] body = request.getContentLengthLong() > maxBytes ? null : read(request.getInputStream(), maxBytes);
        if (body == null) {
            return problem(HttpStatus.CONTENT_TOO_LARGE, "payload_too_large", "Request body is too large",
                    "The body is larger than " + maxBytes + " bytes. Send fewer events per request.");
        }
        @Nullable JsonNode root;
        try {
            root = json.readTree(body);
        } catch (final JacksonException exception) {
            root = null;
        }
        // An empty body is no JSON value at all (a missing node).
        if (root == null || root.isMissingNode()) {
            return problem(HttpStatus.BAD_REQUEST, "invalid_json", "Request body is not valid JSON",
                    "The body could not be parsed as JSON.");
        }
        final @Nullable JsonNode events = root.get("events");
        if (!root.isObject() || root.size() != 1 || events == null || !events.isArray() || events.isEmpty()) {
            return problem(HttpStatus.BAD_REQUEST, "invalid_request", "Request does not match the tracking protocol",
                    "The body must be an object with one member, events: an array of 1 to " + MAX_EVENTS
                            + " events.");
        }
        if (events.size() > MAX_EVENTS) {
            return problem(HttpStatus.CONTENT_TOO_LARGE, "batch_too_large", "Too many events in one request",
                    "The request has " + events.size() + " events; at most " + MAX_EVENTS
                            + " are allowed. Split it into several requests.");
        }
        final List<ValidatedEvent> accepted = new ArrayList<>(events.size());
        final List<EventIssueDTO> rejected = new ArrayList<>();
        final List<EventIssueDTO> warnings = new ArrayList<>();
        long excluded = 0;
        final InetAddress visitor = client;
        final boolean signalled = site.respectDnt() && privacySignal(request);
        for (int index = 0; index < events.size(); index++) {
            switch (EventValidator.validate(events.get(index), index, receivedAt, server)) {
                case EventValidator.Result.Accepted valid
                        when signalled || excluded(site, valid.event(), server, visitor) -> excluded++;
                case EventValidator.Result.Accepted valid -> {
                    // The event_id as sent (it may be in upper case), like the validator's issues.
                    final String eventId = events.get(index).get("event_id").asString();
                    switch (checked(site, valid, index, eventId, server)) {
                        case Checked.Refused refused -> rejected.add(refused.issue());
                        case Checked.Admitted admitted -> {
                            accepted.add(admitted.event());
                            warnings.addAll(admitted.warnings());
                        }
                    }
                }
                case EventValidator.Result.Rejected invalid -> rejected.add(invalid.issue());
            }
        }
        final EventSource source = EventSource.of(site);
        if (accepted.isEmpty() && excluded == 0) {
            counts.count(source, receivedAt, new IngestCounts.Counts(0, 0, 0, rejected.size()));
            diagnostics.write(source, receivedAt, diagnostics(events, rejected, List.of()));
            final ProblemDetail problem = Problems.of(HttpStatus.UNPROCESSABLE_CONTENT, "events_rejected",
                    "No event was accepted", "Every event of the request was rejected; see rejected.");
            problem.setProperty("accepted", 0);
            problem.setProperty("rejected", List.copyOf(rejected));
            problem.setProperty("warnings", List.of());
            return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT)
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .body(problem);
        }
        // Retries of events stored within the window are acknowledged again without being stored (section 7.4).
        final List<ValidatedEvent> unseen = recent.unseen(source, accepted);
        long bots = 0;
        if (!unseen.isEmpty()) {
            final List<EnrichedEvent> enriched = server
                    ? enricher.enrichServer(site, client, unseen)
                    : enricher.enrich(site, client, request.getHeader(HttpHeaders.USER_AGENT), unseen);
            writer.write(source, enriched);
            recent.stored(source, unseen);
            catalogue.record(source, unseen);
            bots = enriched.stream().filter(event -> event.agent().bot()).count();
        }
        counts.count(source, receivedAt, new IngestCounts.Counts(unseen.size() - bots, bots,
                accepted.size() - unseen.size(), rejected.size(), excluded));
        diagnostics.write(source, receivedAt, diagnostics(events, rejected, warnings));
        // Excluded events are acknowledged like stored ones, so that clients do not send them again.
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new TrackingAcceptedDTO(accepted.size() + (int) excluded, rejected, warnings));
    }

    /**
     * Whether the site excludes a valid event (docs/ARCHITECTURE.md feature T10): its page path matches an excluded
     * pattern, or its client address is in an excluded range. The address of a browser event is the client's (or the
     * visitor's address a first-party proxy forwarded); that of a server event is its {@code context.ip}, and a server
     * event without one is not matched by address. The address is only compared, never kept.
     */
    private static boolean excluded(final ResolvedTrackingKey site, final ValidatedEvent event, final boolean server,
            final InetAddress client) {
        if (site.exclusions().isEmpty()) {
            return false;
        }
        final @Nullable InetAddress address = server
                ? (event.context() == null ? null : event.context().ip())
                : client;
        return site.exclusions().excludes(event.url() == null ? null : PageUrls.page(event.url()).pathname(),
                address);
    }

    /**
     * Whether the request carries a browser's Do-Not-Track or Global Privacy Control signal (docs/ARCHITECTURE.md
     * feature T11): the header {@code DNT: 1} or {@code Sec-GPC: 1}. A site that honours them drops all its events.
     */
    static boolean privacySignal(final HttpServletRequest request) {
        return "1".equals(strip(request.getHeader(DNT_HEADER))) || "1".equals(strip(request.getHeader(GPC_HEADER)));
    }

    private static @Nullable String strip(final @Nullable String value) {
        return value == null ? null : value.strip();
    }

    /** What the checks after protocol validation decided for one event. */
    private sealed interface Checked {

        /** Not stored, for this reason. */
        record Refused(EventIssueDTO issue) implements Checked {
        }

        /** Stored as {@code event}, with these warnings. */
        record Admitted(ValidatedEvent event, List<EventIssueDTO> warnings) implements Checked {
        }
    }

    /**
     * Checks an event that is valid by the protocol against the site, in order: the hostname of its {@code url} (not
     * for server requests), the personal-data guard, its schema, and the site's limits of the observed-properties
     * catalogue.
     */
    private Checked checked(final ResolvedTrackingKey site, final EventValidator.Result.Accepted valid,
            final int index, final String eventId, final boolean server) {
        final String at = "/events/" + index + "/";
        final @Nullable String url = valid.event().url();
        if (!server && url != null && !Hostnames.isAllowed(url, site.hostnames())) {
            return new Checked.Refused(new EventIssueDTO(index, eventId, "hostname_not_allowed", at + "url",
                    "The hostname of url is not an allowed hostname of the site."));
        }
        final List<EventIssueDTO> warnings = new ArrayList<>(valid.warnings());
        ValidatedEvent event = valid.event();
        final List<PersonalIssue> personal = new ArrayList<>();
        PersonalData.find(event.properties()).forEach((path, kind) -> personal.add(new PersonalIssue(
                propertyPointer(at, path), "The value of " + path + " looks like " + kind.description() + ".")));
        PersonalData.find(event.url(), event.referrer()).forEach(found -> personal.add(new PersonalIssue(
                at + found.member(), "The " + found.part() + " of " + found.member() + " looks like "
                        + found.kind().description() + ".")));
        if (!personal.isEmpty()) {
            if (site.personalDataGuard() == PersonalDataGuard.BLOCK) {
                final PersonalIssue first = personal.getFirst();
                return new Checked.Refused(new EventIssueDTO(index, eventId, "personal_data_blocked", first.pointer(),
                        first.detail() + " The site blocks such events."));
            }
            event = event.withWarning();
            for (final PersonalIssue found : personal) {
                warnings.add(new EventIssueDTO(index, eventId, "personal_data_suspected", found.pointer(),
                        found.detail()));
            }
        }
        switch (schemas.check(site.siteId(), site.validationMode(), event, index, eventId)) {
            case SchemaValidation.Rejected schemaRejected -> {
                return new Checked.Refused(schemaRejected.issue());
            }
            case SchemaValidation.Stored stored -> {
                if (catalogue.admit(site.siteId(), stored.event()) instanceof ObservedProperties.Limit limit) {
                    return new Checked.Refused(new EventIssueDTO(index, eventId, limit.code(), at + limit.member(),
                            limit.detail()));
                }
                if (stored.warning() != null) {
                    warnings.add(stored.warning());
                }
                return new Checked.Admitted(stored.event(), warnings);
            }
        }
    }

    private static String propertyPointer(final String at, final String path) {
        return at + "properties/" + path.replace('.', '/');
    }

    /** Where an event seems to hold personal data, as a JSON Pointer, and the detail that says what was found. */
    private record PersonalIssue(String pointer, String detail) {
    }


    /** The diagnostics of a request's rejected and warned events, in that order. */
    private static List<Diagnostic> diagnostics(final JsonNode events, final List<EventIssueDTO> rejected,
            final List<EventIssueDTO> warnings) {
        final List<Diagnostic> all = new ArrayList<>(rejected.size() + warnings.size());
        rejected.forEach(issue -> all.add(Diagnostic.of(true, issue, events.get(issue.index()))));
        warnings.forEach(issue -> all.add(Diagnostic.of(false, issue, events.get(issue.index()))));
        return all;
    }

    /**
     * Reads the body, but never more than one byte over the limit, so a body without (or with a false)
     * {@code Content-Length} cannot make the server read more.
     *
     * @return the body, or {@code null} if it is larger than {@code maxBytes}
     */
    private static byte @Nullable [] read(final InputStream in, final int maxBytes) throws IOException {
        final byte[] body = in.readNBytes(maxBytes + 1);
        return body.length > maxBytes ? null : body;
    }

    /**
     * Returns the page the request comes from as the browser states it: the {@code Origin} header, or the
     * {@code Referer} header if there is no {@code Origin} or it is {@code null} (an opaque origin).
     *
     * @return the origin or referrer URL, or {@code null} if the request states neither
     */
    private static @Nullable String origin(final HttpServletRequest request) {
        final @Nullable String origin = request.getHeader(HttpHeaders.ORIGIN);
        if (!isBlank(origin) && !"null".equals(origin.strip())) {
            return origin.strip();
        }
        final @Nullable String referer = request.getHeader(HttpHeaders.REFERER);
        return isBlank(referer) ? null : referer.strip();
    }

    /**
     * Returns the secret API key of a server request: the token of an {@code Authorization: Bearer} header.
     *
     * @return the token, possibly empty, or {@code null} if the request has no bearer credentials (a browser request)
     */
    private static @Nullable String bearer(final HttpServletRequest request) {
        final @Nullable String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authorization == null) {
            return null;
        }
        final String value = authorization.strip();
        final int scheme = "Bearer".length();
        if (!value.regionMatches(true, 0, "Bearer", 0, scheme)
                || value.length() > scheme && !Character.isWhitespace(value.charAt(scheme))) {
            return null;
        }
        return value.substring(scheme).strip();
    }

    /** The answer to a refused API key; an invalid one also counts against the client's limit. */
    private ResponseEntity<ProblemDetail> refused(final ApiKeyRefusedException refused, final InetAddress client) {
        return switch (refused.reason()) {
            case INVALID -> {
                limits.client(client);
                yield problem(HttpStatus.UNAUTHORIZED, "invalid_key", "Tracking key is not valid",
                        "The API key is unknown or was revoked, or a previous secret whose grace period ended. Use a "
                                + "current key from the API keys page.");
            }
            case INSUFFICIENT_SCOPE -> problem(HttpStatus.FORBIDDEN, "insufficient_scope",
                    "API key lacks the required scope",
                    "The API key does not have the events:write scope. Create a key with it.");
            case RATE_LIMITED -> {
                final AuthenticatedApiKey.RateLimit limit = Objects.requireNonNull(refused.rateLimit());
                yield rateLimited(new RateLimiter.Decision(false, limit.limit(), limit.remaining(),
                        limit.resetSeconds()), "Too many tracking requests for this API key.");
            }
        };
    }

    private static boolean acceptedContentType(final @Nullable String contentType) {
        if (contentType == null) {
            return false;
        }
        try {
            final MediaType type = MediaType.parseMediaType(contentType);
            return MediaType.APPLICATION_JSON.equalsTypeAndSubtype(type)
                    || MediaType.TEXT_PLAIN.equalsTypeAndSubtype(type);
        } catch (final InvalidMediaTypeException exception) {
            return false;
        }
    }

    private static boolean isBlank(final @Nullable String value) {
        return value == null || value.isBlank();
    }

    private static ResponseEntity<ProblemDetail> rateLimited(final RateLimiter.Decision decision, final String what) {
        final String seconds = Long.toString(decision.resetSeconds());
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .header(HttpHeaders.RETRY_AFTER, seconds)
                .header(RATE_LIMIT_LIMIT, Integer.toString(decision.limit()))
                .header(RATE_LIMIT_REMAINING, Integer.toString(decision.remaining()))
                .header(RATE_LIMIT_RESET, seconds)
                .body(Problems.of(HttpStatus.TOO_MANY_REQUESTS, "rate_limited", "Too many requests",
                        what + " Retry after the Retry-After header."));
    }

    /** {@code 429 quota_exceeded}: the organization is at the hard limit of its plan until the next period. */
    private static ResponseEntity<ProblemDetail> quotaExceeded(final Instant until, final Instant now) {
        final long seconds = Math.max(1, Duration.between(now, until).toSeconds());
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .header(HttpHeaders.RETRY_AFTER, Long.toString(seconds))
                .body(Problems.of(HttpStatus.TOO_MANY_REQUESTS, "quota_exceeded", "Event quota exceeded",
                        "The organization reached the event limit of its plan. The limit resets at the start of the "
                                + "next billing period; a plan with a larger allowance lifts it sooner."));
    }

    private ResponseEntity<ProblemDetail> problem(
            final HttpStatus status, final String code, final String title, final String detail) {
        final ResponseEntity.BodyBuilder response = ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (status == HttpStatus.SERVICE_UNAVAILABLE) {
            response.header(HttpHeaders.RETRY_AFTER, Long.toString(properties.retryAfter().toSeconds()));
        }
        return response.body(Problems.of(status, code, title, detail));
    }

    /**
     * The body of {@code 202 Accepted} ({@code TrackingAccepted} in contracts/problem-details.schema.json).
     *
     * @param accepted how many events were accepted
     * @param rejected the events that were not stored, each with a reason code
     * @param warnings accepted events that were changed or flagged
     */
    record TrackingAcceptedDTO(int accepted, List<EventIssueDTO> rejected, List<EventIssueDTO> warnings) {

        TrackingAcceptedDTO {
            rejected = List.copyOf(rejected);
            warnings = List.copyOf(warnings);
        }
    }
}

package com.openelements.openmetrics.ingest;

import com.openelements.openmetrics.Problems;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Semaphore;
import org.jspecify.annotations.Nullable;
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
 * code from contracts/reason-codes.yaml: a full bulkhead ({@code 503 service_unavailable}), no tracking key
 * ({@code 401 missing_key}), the content type ({@code 415}), the body size ({@code 413 payload_too_large}, before
 * parsing), JSON ({@code 400 invalid_json}) and the envelope ({@code 400 invalid_request},
 * {@code 413 batch_too_large}). Then each event is checked on its own ({@link EventValidator}): the valid ones are
 * passed to the {@link EventWriter}, and the answer is {@code 202} with {@code accepted}, the {@code rejected}
 * events by index with their reason codes, and {@code warnings}. If no event is valid, nothing is written and the
 * answer is {@code 422 events_rejected} with the same list.
 *
 * <p>Not checked yet: whether the key is valid and the origin and URLs allowed (#48), and rate limits (#49).
 */
@RestController
class TrackingController {

    /** The path of the endpoint. */
    static final String PATH = "/t/v1/events";

    /** Every path of the Tracking API. */
    static final String PATH_PATTERN = "/t/v1/**";

    /** At most this many events per request (tracking protocol, {@code batch_max_events}). */
    static final int MAX_EVENTS = 100;

    private final EventWriter writer;

    /** Reads numbers as exact decimals, so ranges and decimal places are checked on the JSON text. */
    private final ObjectReader json;

    private final IngestProperties properties;

    private final Semaphore bulkhead;

    TrackingController(final EventWriter writer, final JsonMapper json, final IngestProperties properties) {
        this.writer = Objects.requireNonNull(writer, "writer must not be null");
        this.json = EventValidator.reader(Objects.requireNonNull(json, "json must not be null"));
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.bulkhead = new Semaphore(properties.maxConcurrentRequests());
    }

    @PostMapping(PATH)
    ResponseEntity<?> events(
            final HttpServletRequest request,
            @RequestParam(name = "key", required = false) final @Nullable String queryKey,
            @RequestHeader(name = IngestSecurityConfiguration.KEY_HEADER, required = false)
            final @Nullable String headerKey) throws IOException {
        if (!bulkhead.tryAcquire()) {
            return problem(HttpStatus.SERVICE_UNAVAILABLE, "service_unavailable", "Service temporarily unavailable",
                    "Too many tracking requests are being handled. Retry after the Retry-After header.");
        }
        try {
            return handle(request, isBlank(queryKey) ? headerKey : queryKey);
        } finally {
            bulkhead.release();
        }
    }

    private ResponseEntity<?> handle(final HttpServletRequest request, final @Nullable String key) throws IOException {
        final Instant receivedAt = Instant.now();
        if (isBlank(key)) {
            return problem(HttpStatus.UNAUTHORIZED, "missing_key", "Tracking key is missing",
                    "Send the site's tracking key in the key query parameter or the X-OM-Key header.");
        }
        if (!acceptedContentType(request.getContentType())) {
            return problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "unsupported_media_type", "Unsupported content type",
                    "Send the body as application/json or text/plain.");
        }
        final int maxBytes = (int) properties.browserBodyMaxSize().toBytes();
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
        for (int index = 0; index < events.size(); index++) {
            switch (EventValidator.validate(events.get(index), index, receivedAt)) {
                case EventValidator.Result.Accepted valid -> {
                    accepted.add(valid.event());
                    warnings.addAll(valid.warnings());
                }
                case EventValidator.Result.Rejected invalid -> rejected.add(invalid.issue());
            }
        }
        if (accepted.isEmpty()) {
            final ProblemDetail problem = Problems.of(HttpStatus.UNPROCESSABLE_CONTENT, "events_rejected",
                    "No event was accepted", "Every event of the request was rejected; see rejected.");
            problem.setProperty("accepted", 0);
            problem.setProperty("rejected", List.copyOf(rejected));
            problem.setProperty("warnings", List.of());
            return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT)
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .body(problem);
        }
        writer.write(List.copyOf(accepted));
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new TrackingAcceptedDTO(accepted.size(), rejected, warnings));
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

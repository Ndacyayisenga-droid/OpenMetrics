package com.openmetrics.ingest;

import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.StringNode;

/**
 * One rejected or warned event of a tracking request, as the diagnostics store keeps it (docs/ARCHITECTURE.md feature
 * D4, ClickHouse table {@code ingest_diagnostics}).
 *
 * @param rejected {@code true} if the event was rejected, {@code false} if it was stored with a warning
 * @param issue the reason code, pointer and detail, as in the response
 * @param eventId the event's {@code event_id} as sent, cut to {@value #MAX_EVENT_ID_LENGTH} characters; {@code null}
 *     if it was not a string
 * @param eventName the event's {@code name} as sent, cut to {@value #MAX_NAME_LENGTH} characters; {@code null} if it
 *     was not a string
 * @param payload the event as sent, without its {@code context} (the end user's address and user agent from a server,
 *     never stored) and the query and fragment of {@code url} and {@code referrer}, with every
 *     string that looks like personal data ({@link PersonalData}) replaced by {@value #REDACTED}, cut to
 *     {@value #MAX_PAYLOAD_LENGTH} characters
 */
record Diagnostic(boolean rejected, EventIssueDTO issue, @Nullable String eventId, @Nullable String eventName,
        String payload) {

    /** The longest event name kept. */
    static final int MAX_NAME_LENGTH = 120;

    /** The longest event ID kept. */
    static final int MAX_EVENT_ID_LENGTH = 64;

    /** The longest payload kept. */
    static final int MAX_PAYLOAD_LENGTH = 1_024;

    /** What replaces a string that looks like personal data. */
    static final String REDACTED = "[redacted]";

    /** URL members whose query and fragment are removed, since they can hold personal data or secrets. */
    private static final Set<String> URL_MEMBERS = Set.of("url", "referrer");

    private static final JsonMapper JSON = JsonMapper.builder().build();

    Diagnostic {
        Objects.requireNonNull(issue, "issue must not be null");
        Objects.requireNonNull(payload, "payload must not be null");
    }

    /**
     * Creates the diagnostic of an event.
     *
     * @param rejected whether the event was rejected
     * @param issue its reason
     * @param event the event as sent, any JSON value
     * @return the diagnostic
     */
    static Diagnostic of(final boolean rejected, final EventIssueDTO issue, final JsonNode event) {
        Objects.requireNonNull(issue, "issue must not be null");
        Objects.requireNonNull(event, "event must not be null");
        return new Diagnostic(rejected, issue, text(event, "event_id", MAX_EVENT_ID_LENGTH),
                text(event, "name", MAX_NAME_LENGTH), payload(event));
    }

    /** A string member of the event, cut to {@code max} characters; {@code null} if it is missing or not a string. */
    private static @Nullable String text(final JsonNode event, final String member, final int max) {
        final @Nullable JsonNode value = event.isObject() ? event.get(member) : null;
        return value != null && value.isString() ? cut(value.asString(), max) : null;
    }

    private static String payload(final JsonNode event) {
        final JsonNode kept = event.deepCopy();
        if (kept instanceof ObjectNode object) {
            object.remove("context");
            for (final String member : URL_MEMBERS) {
                final @Nullable JsonNode url = object.get(member);
                if (url != null && url.isString()) {
                    object.put(member, withoutQuery(url.asString()));
                }
            }
        }
        return cut(JSON.writeValueAsString(redacted(kept)), MAX_PAYLOAD_LENGTH);
    }

    /** The value with every string that looks like personal data replaced, at any depth. */
    private static JsonNode redacted(final JsonNode value) {
        if (value.isString()) {
            return PersonalData.find(value.asString()).isPresent() ? StringNode.valueOf(REDACTED) : value;
        }
        if (value instanceof ObjectNode object) {
            object.propertyNames().forEach(name -> object.set(name, redacted(object.get(name))));
        } else if (value instanceof ArrayNode array) {
            for (int i = 0; i < array.size(); i++) {
                array.set(i, redacted(array.get(i)));
            }
        }
        return value;
    }

    private static String withoutQuery(final String url) {
        final int query = url.indexOf('?');
        final int fragment = url.indexOf('#');
        final int end = query < 0 ? fragment : fragment < 0 ? query : Math.min(query, fragment);
        return end < 0 ? url : url.substring(0, end);
    }

    /** The text cut to at most {@code max} characters (code points). */
    static String cut(final String text, final int max) {
        if (text.length() <= max || text.codePointCount(0, text.length()) <= max) {
            return text;
        }
        return text.substring(0, text.offsetByCodePoints(0, max));
    }
}

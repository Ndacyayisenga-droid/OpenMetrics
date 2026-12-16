package com.openelements.openmetrics.ingest;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * One event of a tracking request that was rejected or accepted with a warning ({@code EventIssue} in
 * contracts/problem-details.schema.json).
 *
 * @param index the event's zero-based position in the request's {@code events} array
 * @param eventId the event's {@code event_id}, if it was present and a UUID
 * @param code the reason code from contracts/reason-codes.yaml
 * @param pointer JSON Pointer to the offending member, or {@code null}; names fields, never values
 * @param detail a human-readable explanation that never echoes values
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
record EventIssueDTO(
        int index,
        @JsonProperty("event_id") @Nullable String eventId,
        String code,
        @Nullable String pointer,
        @Nullable String detail) {

    /** The longest pointer the contract allows; longer ones are left out. */
    static final int MAX_POINTER_LENGTH = 300;

    EventIssueDTO {
        Objects.requireNonNull(code, "code must not be null");
        if (pointer != null && pointer.length() > MAX_POINTER_LENGTH) {
            pointer = null;
        }
    }
}

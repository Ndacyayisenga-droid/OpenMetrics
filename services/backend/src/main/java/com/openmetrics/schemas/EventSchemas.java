package com.openmetrics.schemas;

import com.openmetrics.FieldError;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.ValidationFailedException;
import com.openmetrics.audit.Actor;
import com.openmetrics.audit.AuditLog;
import com.openmetrics.audit.Target;
import com.openmetrics.sites.SiteAccess;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * Event schemas (contracts/openapi.yaml, Event schemas tag): for each event name of a site, its properties with their
 * types, which are required and which values are allowed. Every member reads them; owners and admins create, change
 * and delete them. A change adds a version; earlier versions stay readable.
 */
@Service
@OnlyInRoles(Role.APP)
class EventSchemas {

    /** A site has at most this many schemas, as it has at most this many event names (tracking protocol). */
    static final int MAX_SCHEMAS = 500;

    /** A schema has at most this many versions (contracts/openapi.yaml, {@code EventSchema.version}). */
    static final int MAX_VERSIONS = 1000;

    /** A string allowed value has at most this many characters, as a property value (tracking protocol). */
    static final int MAX_STRING_LENGTH = 1024;

    /** The largest integer a property keeps exactly: ClickHouse stores numbers as Float64 (ADR 009). */
    static final BigInteger MAX_INTEGER = BigInteger.valueOf((1L << 53) - 1);

    private static final String NOT_FOUND = "This event has no schema.";

    private final SiteAccess siteAccess;

    private final EventSchemaRepository schemas;

    private final AuditLog auditLog;

    EventSchemas(final SiteAccess siteAccess, final EventSchemaRepository schemas, final AuditLog auditLog) {
        this.siteAccess = Objects.requireNonNull(siteAccess, "siteAccess must not be null");
        this.schemas = Objects.requireNonNull(schemas, "schemas must not be null");
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog must not be null");
    }

    /** The latest version of each schema of a site the user can read, sorted by event name; see the repository. */
    List<StoredEventSchema> list(final UUID userId, final UUID siteId, final @Nullable UUID afterId,
            final int limit) {
        siteAccess.readable(userId, siteId);
        return schemas.listLatest(siteId, afterId, limit);
    }

    /** The latest version of an event's schema. */
    StoredEventSchema latest(final UUID userId, final UUID siteId, final String eventName) {
        siteAccess.readable(userId, siteId);
        return schemas.latest(siteId, eventName).orElseThrow(() -> new EventSchemaNotFoundException(NOT_FOUND));
    }

    /** A version of an event's schema. */
    StoredEventSchema version(final UUID userId, final UUID siteId, final String eventName, final int version) {
        siteAccess.readable(userId, siteId);
        return schemas.find(siteId, eventName, version)
                .orElseThrow(() -> new EventSchemaNotFoundException("This event's schema has no version " + version + "."));
    }

    /** The versions of an event's schema, newest first; see the repository. */
    List<StoredEventSchema> versions(final UUID userId, final UUID siteId, final String eventName,
            final @Nullable UUID afterId, final int limit) {
        siteAccess.readable(userId, siteId);
        if (schemas.latestVersion(siteId, eventName).isEmpty()) {
            throw new EventSchemaNotFoundException(NOT_FOUND);
        }
        return schemas.listVersions(siteId, eventName, afterId, limit);
    }

    @Transactional
    StoredEventSchema create(final UUID userId, final UUID siteId, final String eventName, final Input input) {
        final ReadableSite site = manageable(userId, siteId);
        final Definition definition = definition(input);
        schemas.lock(siteId);
        if (schemas.latestVersion(siteId, eventName).isPresent()) {
            throw new EventSchemaConflictException("This event already has a schema. Change it to add a version.");
        }
        if (schemas.count(siteId) >= MAX_SCHEMAS) {
            throw new EventSchemaConflictException("A site has at most " + MAX_SCHEMAS + " event schemas.");
        }
        final StoredEventSchema created = insert(siteId, eventName, 1, definition, userId);
        record(userId, site, "event_schema.created", created);
        return created;
    }

    @Transactional
    StoredEventSchema update(final UUID userId, final UUID siteId, final String eventName, final Input input) {
        final ReadableSite site = manageable(userId, siteId);
        final Definition definition = definition(input);
        schemas.lock(siteId);
        final int latest = schemas.latestVersion(siteId, eventName)
                .orElseThrow(() -> new EventSchemaNotFoundException(NOT_FOUND));
        if (latest >= MAX_VERSIONS) {
            throw new EventSchemaConflictException("A schema has at most " + MAX_VERSIONS
                    + " versions. Delete it and create it again to start over.");
        }
        final StoredEventSchema updated = insert(siteId, eventName, latest + 1, definition, userId);
        record(userId, site, "event_schema.updated", updated);
        return updated;
    }

    @Transactional
    void delete(final UUID userId, final UUID siteId, final String eventName) {
        final ReadableSite site = manageable(userId, siteId);
        if (!schemas.delete(siteId, eventName)) {
            throw new EventSchemaNotFoundException(NOT_FOUND);
        }
        auditLog.record(Actor.user(userId), "event_schema.deleted", Target.of(site.organizationId(), "site",
                site.siteId()), Map.of("event_name", eventName));
    }

    private StoredEventSchema insert(final UUID siteId, final String eventName, final int version,
            final Definition definition, final UUID userId) {
        try {
            return schemas.insert(siteId, eventName, version, definition.description(), definition.properties(),
                    userId);
        } catch (final DuplicateKeyException exception) {
            throw new EventSchemaConflictException("The schema was changed at the same time. Try again.");
        }
    }

    private ReadableSite manageable(final UUID userId, final UUID siteId) {
        final ReadableSite site = siteAccess.readable(userId, siteId);
        if (!siteAccess.manageable(userId, siteId)) {
            throw new EventSchemaForbiddenException("Only owners and admins can change event schemas.");
        }
        return site;
    }

    private void record(final UUID userId, final ReadableSite site, final String action,
            final StoredEventSchema schema) {
        auditLog.record(Actor.user(userId), action, Target.of(site.organizationId(), "site", site.siteId()),
                Map.of("event_name", schema.eventName(), "version", String.valueOf(schema.version())));
    }

    /** Checks a schema as sent and returns its definition. */
    static Definition definition(final Input input) {
        final List<FieldError> errors = new ArrayList<>();
        if (input.description() != null && input.description().isBlank()) {
            errors.add(new FieldError("/description", FieldError.INVALID_FORMAT,
                    "A description has at least one character other than spaces; leave it out for none."));
        }
        final List<PropertySpec> properties = new ArrayList<>();
        final Set<String> paths = new HashSet<>();
        for (int i = 0; i < input.properties().size(); i++) {
            final PropertyInput property = input.properties().get(i);
            final String pointer = "/properties/" + i;
            if (!paths.add(property.path())) {
                errors.add(new FieldError(pointer + "/path", "duplicate", "The schema has this path already."));
            }
            if (property.description() != null && property.description().isBlank()) {
                errors.add(new FieldError(pointer + "/description", FieldError.INVALID_FORMAT,
                        "A description has at least one character other than spaces; leave it out for none."));
            }
            properties.add(new PropertySpec(property.path(), property.type(), property.required(),
                    allowedValues(property, pointer, errors), property.description()));
        }
        for (int i = 0; i < input.properties().size(); i++) {
            final String path = input.properties().get(i).path();
            if (paths.stream().anyMatch(other -> other.startsWith(path + "."))) {
                errors.add(new FieldError("/properties/" + i + "/path", FieldError.INVALID_FORMAT, "Another path"
                        + " starts with " + path + ".: an object has properties, not a value of its own."));
            }
        }
        if (!errors.isEmpty()) {
            throw new ValidationFailedException(errors.toArray(FieldError[]::new));
        }
        return new Definition(input.description(), properties);
    }

    private static @Nullable List<Object> allowedValues(final PropertyInput property, final String pointer,
            final List<FieldError> errors) {
        final List<JsonNode> nodes = property.allowedValues();
        if (nodes == null || nodes.isEmpty()) {
            return null;
        }
        final ValueType type = property.type().element();
        if (type == ValueType.BOOLEAN) {
            errors.add(new FieldError(pointer + "/allowed_values", "out_of_range",
                    "A boolean property has no allowed values."));
            return null;
        }
        final List<Object> values = new ArrayList<>();
        final Set<Object> seen = new HashSet<>();
        for (int j = 0; j < nodes.size(); j++) {
            final String valuePointer = pointer + "/allowed_values/" + j;
            final Object value = allowedValue(type, nodes.get(j), valuePointer, errors);
            if (value == null) {
                continue;
            }
            if (!seen.add(value instanceof BigDecimal number ? number.stripTrailingZeros() : value)) {
                errors.add(new FieldError(valuePointer, "duplicate", "The value is listed already."));
            }
            values.add(value);
        }
        return values;
    }

    /** The value as its type stores it, or {@code null} after adding an error. */
    private static @Nullable Object allowedValue(final ValueType type, final JsonNode node, final String pointer,
            final List<FieldError> errors) {
        switch (type) {
            case STRING -> {
                if (!node.isString()) {
                    errors.add(new FieldError(pointer, "invalid_type", "A string property allows strings."));
                    return null;
                }
                final String text = node.asString();
                if (text.length() > MAX_STRING_LENGTH) {
                    errors.add(new FieldError(pointer, "too_long",
                            "An allowed value has at most " + MAX_STRING_LENGTH + " characters."));
                    return null;
                }
                return text;
            }
            case INTEGER -> {
                if (!node.isNumber() || node.decimalValue().stripTrailingZeros().scale() > 0) {
                    errors.add(new FieldError(pointer, "invalid_type", "An integer property allows integers."));
                    return null;
                }
                final BigInteger number = node.decimalValue().toBigIntegerExact();
                if (number.abs().compareTo(MAX_INTEGER) > 0) {
                    errors.add(new FieldError(pointer, "out_of_range",
                            "An integer is between -" + MAX_INTEGER + " and " + MAX_INTEGER + "."));
                    return null;
                }
                return number.longValueExact();
            }
            default -> {
                if (!node.isNumber()) {
                    errors.add(new FieldError(pointer, "invalid_type", "A decimal property allows numbers."));
                    return null;
                }
                return node.decimalValue();
            }
        }
    }

    /**
     * A schema as sent, not yet checked.
     *
     * @param description what the event means, or {@code null}
     * @param properties the properties
     */
    record Input(@Nullable String description, List<PropertyInput> properties) {

        Input {
            properties = List.copyOf(properties);
        }
    }

    /**
     * A property as sent, not yet checked.
     *
     * @param path the flattened path, in the format the contract checks
     * @param type the type of its value
     * @param required whether every event must have it
     * @param allowedValues the values it may have, as sent; {@code null} or empty for any value of its type
     * @param description what it means, or {@code null}
     */
    record PropertyInput(String path, ValueType type, boolean required, @Nullable List<JsonNode> allowedValues,
            @Nullable String description) {
    }

    /**
     * A checked schema version.
     *
     * @param description what the event means, or {@code null}
     * @param properties the properties, each path once
     */
    record Definition(@Nullable String description, List<PropertySpec> properties) {
    }
}

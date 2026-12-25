package com.openmetrics.ingest;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import com.github.benmanes.caffeine.cache.Ticker;
import com.openmetrics.schemas.lookup.EventSchemaLookup;
import com.openmetrics.schemas.lookup.PropertyRule;
import com.openmetrics.schemas.lookup.SchemaRules;
import com.openmetrics.sites.trackingkeys.ValidationMode;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Checks events against the site's event schemas in the environment's validation mode (docs/ARCHITECTURE.md feature
 * D3, contracts/reason-codes.yaml): {@code off} checks nothing; {@code warn} stores an event that breaks its schema,
 * marked {@code warned}, with the warning {@code schema_warning}; {@code enforce} rejects it with
 * {@code schema_violation}, and an event whose name has no schema with {@code unknown_event}. Pageviews are never
 * checked.
 *
 * <p>An event is checked against the version in its {@code schema_version}, or the latest version. A version that
 * does not exist breaks the schema. The check: every required property is sent (a {@code null} counts as not sent);
 * every declared property that is sent has the declared type (an integer is also a decimal, and an empty array
 * matches every array type); and its value, or each element of an array, is one of the allowed values, if the
 * schema lists them. Properties the schema does not declare are allowed.
 *
 * <p>Schemas are read through the {@code schemas :: lookup} interface and kept in memory for
 * {@link IngestProperties#keyCacheTtl()}, like tracking keys, so a changed schema applies at most that long after the
 * change. A failed lookup is not cached; its exception reaches the caller.
 */
@Component
class SchemaValidation {

    /** The schema of one event name and version ({@code null} for the latest) of a site. */
    record Key(UUID siteId, String eventName, @Nullable Integer version) {

        Key {
            Objects.requireNonNull(siteId, "siteId must not be null");
            Objects.requireNonNull(eventName, "eventName must not be null");
        }
    }

    /** What the check decided for one event. */
    sealed interface Outcome {
    }

    /**
     * The event is stored.
     *
     * @param event the event, marked {@code valid} or {@code warned} if it was checked
     * @param warning the {@code schema_warning}, or {@code null}
     */
    record Stored(ValidatedEvent event, @Nullable EventIssueDTO warning) implements Outcome {

        Stored {
            Objects.requireNonNull(event, "event must not be null");
        }
    }

    /**
     * The event is rejected.
     *
     * @param issue the {@code schema_violation} or {@code unknown_event}
     */
    record Rejected(EventIssueDTO issue) implements Outcome {

        Rejected {
            Objects.requireNonNull(issue, "issue must not be null");
        }
    }

    /** Where and why an event breaks its schema; names fields, never values. */
    private record Problem(String member, String detail) {
    }

    private final LoadingCache<Key, Optional<SchemaRules>> cache;

    @Autowired
    SchemaValidation(final EventSchemaLookup lookup, final IngestProperties properties) {
        this(key -> Objects.requireNonNull(lookup, "lookup must not be null")
                .find(key.siteId(), key.eventName(), key.version()), properties, Ticker.systemTicker());
    }

    /**
     * Creates the check.
     *
     * @param lookup reads a schema that is not cached; may throw
     * @param properties the cache's lifetime and size
     * @param ticker the clock of the cache's lifetime
     */
    SchemaValidation(final Function<Key, Optional<SchemaRules>> lookup,
            final IngestProperties properties, final Ticker ticker) {
        Objects.requireNonNull(lookup, "lookup must not be null");
        Objects.requireNonNull(properties, "properties must not be null");
        Objects.requireNonNull(ticker, "ticker must not be null");
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(properties.keyCacheTtl())
                .maximumSize(properties.keyCacheMaxSize())
                .ticker(ticker)
                .build(lookup::apply);
    }

    /**
     * Checks one event.
     *
     * @param siteId the site of the tracking key
     * @param mode the validation mode of the key's environment
     * @param event the event, valid by the protocol
     * @param index the event's position in the request
     * @param eventId the event's {@code event_id} as sent
     * @return whether the event is stored, and how it is marked
     * @throws RuntimeException if a schema had to be read and that failed (for example
     *     {@code DataAccessException} while PostgreSQL is unreachable)
     */
    Outcome check(final UUID siteId, final ValidationMode mode, final ValidatedEvent event, final int index,
            final String eventId) {
        if (mode == ValidationMode.OFF || "pageview".equals(event.name())) {
            return new Stored(event, null);
        }
        final Optional<SchemaRules> schema = cache.get(new Key(siteId, event.name(), event.schemaVersion()));
        final @Nullable Problem problem;
        if (schema.isPresent()) {
            problem = problem(event.properties(), schema.get());
        } else if (event.schemaVersion() != null && cache.get(new Key(siteId, event.name(), null)).isPresent()) {
            problem = new Problem("schema_version", "The event's schema has no version with this number.");
        } else if (mode == ValidationMode.ENFORCE) {
            return new Rejected(new EventIssueDTO(index, eventId, "unknown_event", pointer(index, "name"),
                    "No schema is registered for this event name, and the environment's validation mode is "
                            + "enforce."));
        } else {
            return new Stored(event, null);
        }
        if (problem == null) {
            return new Stored(event.checked(true), null);
        }
        if (mode == ValidationMode.ENFORCE) {
            return new Rejected(new EventIssueDTO(index, eventId, "schema_violation", pointer(index, problem.member()),
                    problem.detail()));
        }
        return new Stored(event.checked(false), new EventIssueDTO(index, eventId, "schema_warning",
                pointer(index, problem.member()), problem.detail()));
    }

    /** The first property, by path, that breaks the schema; {@code null} if the event matches it. */
    private static @Nullable Problem problem(final ValidatedEvent.Properties properties, final SchemaRules schema) {
        for (final PropertyRule rule : schema.properties()) {
            final String member = "properties/" + rule.path().replace('.', '/');
            final @Nullable String sent = properties.types().get(rule.path());
            if (sent == null || "null".equals(sent)) {
                if (rule.required()) {
                    return new Problem(member, "The property " + rule.path() + " is required by schema version "
                            + schema.version() + ".");
                }
                continue;
            }
            final @Nullable List<String> array = properties.arrays().get(rule.path());
            if (!matches(rule.type(), sent, array != null && array.isEmpty())) {
                return new Problem(member, "The property " + rule.path() + " must be of type " + rule.type()
                        + " (schema version " + schema.version() + ").");
            }
            final @Nullable Set<String> allowed = rule.allowedValues();
            if (allowed != null && !values(properties, rule.path(), sent, array).stream().allMatch(allowed::contains)) {
                return new Problem(member, "The property " + rule.path() + " has a value that schema version "
                        + schema.version() + " does not allow.");
            }
        }
        return null;
    }

    private static boolean matches(final String declared, final String sent, final boolean emptyArray) {
        return declared.equals(sent)
                || ("decimal".equals(declared) && "integer".equals(sent))
                || ("decimal[]".equals(declared) && "integer[]".equals(sent))
                || (emptyArray && declared.endsWith("[]"));
    }

    /** The values of a property of the declared type, numbers written as {@link PropertyRule#canonical}. */
    private static List<String> values(final ValidatedEvent.Properties properties, final String path,
            final String sent, final @Nullable List<String> array) {
        if (array != null) {
            return sent.startsWith("string") || sent.startsWith("boolean") ? array
                    : array.stream().map(item -> PropertyRule.canonical(new BigDecimal(item))).toList();
        }
        return switch (sent) {
            case "string" -> List.of(properties.strings().get(path));
            case "integer", "decimal" ->
                List.of(PropertyRule.canonical(new BigDecimal(Double.toString(properties.numbers().get(path)))));
            default -> List.of(String.valueOf(properties.booleans().get(path)));
        };
    }

    private static String pointer(final int index, final String member) {
        return "/events/" + index + "/" + member;
    }
}

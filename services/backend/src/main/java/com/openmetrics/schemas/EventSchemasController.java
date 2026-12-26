package com.openmetrics.schemas;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.PageCursor;
import com.openmetrics.Role;
import com.openmetrics.api.EventSchemasApi;
import com.openmetrics.api.model.EventSchema;
import com.openmetrics.api.model.EventSchemaCreate;
import com.openmetrics.api.model.EventSchemaPage;
import com.openmetrics.api.model.EventSchemaUpdate;
import com.openmetrics.api.model.PropertyDefinition;
import com.openmetrics.api.model.PropertyDefinitionInput;
import com.openmetrics.api.model.PropertyType;
import com.openmetrics.identity.UserProfiles;
import com.openmetrics.keys.ApiKeyAuthentication;
import com.openmetrics.keys.AuthenticatedApiKey;
import com.openmetrics.sites.SiteAccess;
import com.openmetrics.sites.SiteAccess.ReadableSite;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * The Event schemas endpoints of the contract ({@link EventSchemasApi}): list, read, create, change and delete a site's
 * event schemas and read their versions. The {@code Idempotency-Key} header is handled before the request gets here
 * (identity module). The reads also accept a secret API key with {@code schemas:read} (checked by the API keys
 * module), for a site of the key's organization; changes need a signed-in owner or admin.
 */
@RestController
@OnlyInRoles(Role.APP)
class EventSchemasController implements EventSchemasApi {

    private final UserProfiles userProfiles;

    private final SiteAccess siteAccess;

    private final EventSchemas schemas;

    private final Clock clock;

    EventSchemasController(final UserProfiles userProfiles, final SiteAccess siteAccess, final EventSchemas schemas,
            final Clock clock) {
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.siteAccess = Objects.requireNonNull(siteAccess, "siteAccess must not be null");
        this.schemas = Objects.requireNonNull(schemas, "schemas must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Authorizes reading the site's schemas: with a secret API key ({@code schemas:read}), a site of the key's
     * organization; with a user's access token, a site the user may read.
     */
    private ReadableSite readable(final UUID siteId) {
        final Optional<AuthenticatedApiKey> apiKey = ApiKeyAuthentication.current();
        return apiKey.isPresent()
                ? siteAccess.readableInOrganization(apiKey.get().organizationId(), siteId)
                : siteAccess.readable(userProfiles.current().id(), siteId);
    }

    @Override
    public ResponseEntity<EventSchemaPage> listEventSchemas(final UUID siteId, final Integer limit,
            final @Nullable String cursor) {
        return ResponseEntity.ok(page(limit, cursor,
                afterId -> schemas.list(readable(siteId), afterId, limit + 1)));
    }

    @Override
    public ResponseEntity<EventSchema> createEventSchema(final UUID siteId, final EventSchemaCreate eventSchemaCreate,
            final @Nullable String idempotencyKey) {
        return ResponseEntity.status(HttpStatus.CREATED).body(schema(schemas.create(userProfiles.current().id(),
                siteId, eventSchemaCreate.eventName(),
                input(eventSchemaCreate.description(), eventSchemaCreate.properties()))));
    }

    @Override
    public ResponseEntity<EventSchema> getEventSchema(final UUID siteId, final String eventName) {
        return ResponseEntity.ok(schema(schemas.latest(readable(siteId), eventName)));
    }

    @Override
    public ResponseEntity<EventSchema> updateEventSchema(final UUID siteId, final String eventName,
            final EventSchemaUpdate eventSchemaUpdate, final @Nullable String idempotencyKey) {
        return ResponseEntity.ok(schema(schemas.update(userProfiles.current().id(), siteId, eventName,
                input(eventSchemaUpdate.description(), eventSchemaUpdate.properties()))));
    }

    @Override
    public ResponseEntity<Void> deleteEventSchema(final UUID siteId, final String eventName,
            final @Nullable String idempotencyKey) {
        schemas.delete(userProfiles.current().id(), siteId, eventName);
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<EventSchemaPage> listEventSchemaVersions(final UUID siteId, final String eventName,
            final Integer limit, final @Nullable String cursor) {
        return ResponseEntity.ok(page(limit, cursor,
                afterId -> schemas.versions(readable(siteId), eventName, afterId, limit + 1)));
    }

    @Override
    public ResponseEntity<EventSchema> getEventSchemaVersion(final UUID siteId, final String eventName,
            final Integer version) {
        return ResponseEntity.ok(schema(schemas.version(readable(siteId), eventName, version)));
    }

    /** One more row than {@code limit} is loaded, to know whether another page follows. */
    private EventSchemaPage page(final int limit, final @Nullable String cursor,
            final Function<@Nullable UUID, List<StoredEventSchema>> load) {
        final Instant now = clock.instant();
        final UUID afterId = cursor == null ? null : PageCursor.parse(cursor, now).lastId();
        final List<StoredEventSchema> rows = load.apply(afterId);
        final List<StoredEventSchema> page = rows.subList(0, Math.min(limit, rows.size()));
        final String nextCursor = rows.size() > limit ? new PageCursor(page.getLast().id(), now).encode() : null;
        return new EventSchemaPage(page.stream().map(EventSchemasController::schema).toList(), nextCursor);
    }

    private static EventSchemas.Input input(final @Nullable String description,
            final List<PropertyDefinitionInput> properties) {
        return new EventSchemas.Input(description, properties.stream()
                .map(property -> new EventSchemas.PropertyInput(property.path(),
                        ValueType.fromApiName(property.type().getValue()), Boolean.TRUE.equals(property.required()),
                        property.allowedValues(), property.description()))
                .toList());
    }

    private static EventSchema schema(final StoredEventSchema schema) {
        return new EventSchema(schema.eventName(), schema.version(), schema.description(),
                schema.properties().stream().map(EventSchemasController::property).toList(),
                schema.createdAt().atOffset(ZoneOffset.UTC));
    }

    private static PropertyDefinition property(final PropertySpec property) {
        final List<Object> values = property.allowedValues();
        return new PropertyDefinition(property.path(), PropertyType.fromValue(property.type().apiName()),
                property.required(), values == null ? null : values.stream().map(EventSchemasController::node).toList(),
                property.description());
    }

    private static JsonNode node(final Object value) {
        return switch (value) {
            case String text -> JsonNodeFactory.instance.stringNode(text);
            case Long number -> JsonNodeFactory.instance.numberNode(number);
            case BigDecimal number -> JsonNodeFactory.instance.numberNode(number);
            default -> throw new IllegalArgumentException("Not an allowed value: " + value.getClass());
        };
    }
}

import type { Schemas } from "@openmetrics/api-client";
import { ApiError } from "@openmetrics/api-client";
import { getDataSource } from "@/lib/data/source";
import type {
  EnvironmentValidation,
  EventSchemaVersion,
  ObservedEventName,
  ObservedProperty,
} from "@/lib/data/types";

/** A schema version from the contract's `EventSchema`. */
export function toSchemaVersion(schema: Schemas["EventSchema"]): EventSchemaVersion {
  return {
    eventName: schema.event_name,
    version: schema.version,
    description: schema.description ?? null,
    properties: schema.properties.map((property) => ({
      path: property.path,
      type: property.type,
      required: property.required,
      allowedValues: property.allowed_values ?? null,
      description: property.description ?? null,
    })),
    createdAt: schema.created_at,
  };
}

/** What the Event Schemas page shows: the schemas, the names sent without one, and each environment's mode. */
export interface SchemasOverview {
  schemas: EventSchemaVersion[];
  unschematized: ObservedEventName[];
  environments: EnvironmentValidation[];
}

/** The site's schemas, the event names it sent that have none (pageviews left out: they are never checked), and its environments. */
export async function getSchemasOverview(siteId: string): Promise<SchemasOverview> {
  const source = await getDataSource();
  const [schemas, observed, environments] = await Promise.all([
    source.listEventSchemas(siteId),
    source.listObservedEvents(siteId),
    source.listEnvironments(siteId),
  ]);
  const named = new Set(schemas.map((schema) => schema.event_name));
  return {
    schemas: schemas.map(toSchemaVersion),
    unschematized: observed
      .filter((event) => event.event_name !== "pageview" && !named.has(event.event_name))
      .map((event) => ({
        eventName: event.event_name,
        firstSeenAt: event.first_seen_at,
        lastSeenAt: event.last_seen_at,
        propertyCount: event.property_count,
      })),
    environments: environments.map((environment) => ({
      name: environment.name,
      validationMode: environment.validation_mode,
    })),
  };
}

/** Every version of a schema, newest first; null if the site has no schema for the name. */
export async function getSchemaVersions(siteId: string, eventName: string): Promise<EventSchemaVersion[] | null> {
  try {
    const versions = await (await getDataSource()).listEventSchemaVersions(siteId, eventName);
    return versions.length > 0 ? versions.map(toSchemaVersion) : null;
  } catch (error) {
    if (error instanceof ApiError && error.status === 404) return null;
    throw error;
  }
}

/** The properties seen with an event name; empty if the site never sent it. */
export async function getObservedProperties(siteId: string, eventName: string): Promise<ObservedProperty[]> {
  try {
    const event = await (await getDataSource()).getObservedEvent(siteId, eventName);
    return event.properties.map((property) => ({
      path: property.path,
      types: [...property.types],
      lastSeenAt: property.last_seen_at,
    }));
  } catch (error) {
    if (error instanceof ApiError && error.status === 404) return [];
    throw error;
  }
}

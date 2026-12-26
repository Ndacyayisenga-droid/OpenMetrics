import { canonical, flatten, type FlatProperty, type Issue, type TrackingEvent } from "./events.js";

// The check of events against a site's event schemas, as the server runs it in the environment's validation mode
// (SchemaValidation in the backend, docs/ARCHITECTURE.md feature D3).

/** A property type of an event schema. */
export type PropertyType =
  "string" | "integer" | "decimal" | "boolean" | "string[]" | "integer[]" | "decimal[]" | "boolean[]";

/** A property of an event schema, as the API returns it. */
export interface PropertyDefinition {
  path: string;
  type: PropertyType;
  required: boolean;
  allowed_values: (string | number)[] | null;
  description: string | null;
}

/** One version of an event schema, as the API returns it (EventSchema in contracts/openapi.yaml). */
export interface EventSchema {
  event_name: string;
  version: number;
  description: string | null;
  properties: PropertyDefinition[];
  created_at: string;
}

/** The validation modes that check schemas. */
export type ValidationMode = "warn" | "enforce";

/** Finds a schema: the latest version of a name without a version. Resolves to undefined if there is none. */
export type SchemaSource = (eventName: string, version?: number) => Promise<EventSchema | undefined>;

function matches(declared: string, sent: string, emptyArray: boolean): boolean {
  return (
    declared == sent ||
    (declared == "decimal" && sent == "integer") ||
    (declared == "decimal[]" && sent == "integer[]") ||
    (emptyArray && declared.endsWith("[]"))
  );
}

/** The first property, by path, that breaks the schema, as a member below the event and a detail. */
export function problem(event: TrackingEvent, schema: EventSchema): { member: string; detail: string } | undefined {
  const flat = event.properties === undefined ? { paths: new Map<string, FlatProperty>() } : flatten(event.properties);
  if ("code" in flat) return undefined; // the protocol check reports it
  const rules = [...schema.properties].sort((a, b) => (a.path < b.path ? -1 : a.path > b.path ? 1 : 0));
  for (const rule of rules) {
    const member = "properties/" + rule.path.replace(/\./g, "/");
    const sent = flat.paths.get(rule.path);
    if (sent === undefined || sent.type == "null") {
      if (rule.required) {
        return { member, detail: `The property ${rule.path} is required by schema version ${schema.version}.` };
      }
      continue;
    }
    if (!matches(rule.type, sent.type, sent.array && sent.values.length == 0)) {
      return {
        member,
        detail: `The property ${rule.path} must be of type ${rule.type} (schema version ${schema.version}).`,
      };
    }
    if (rule.allowed_values && rule.allowed_values.length > 0) {
      const allowed = new Set(
        rule.allowed_values.map((value) => (typeof value == "number" ? canonical(value) : value)),
      );
      if (!sent.values.every((value) => allowed.has(value))) {
        return {
          member,
          detail: `The property ${rule.path} has a value that schema version ${schema.version} does not allow.`,
        };
      }
    }
  }
  return undefined;
}

/**
 * Checks events against their schemas in a validation mode, as the server would when they are sent. Pageviews are
 * never checked. In enforce mode an event whose name has no schema is unknown_event and a broken schema is
 * schema_violation, both errors; in warn mode a broken schema is schema_warning, a warning, and unknown names pass.
 */
export async function checkSchemas(
  events: TrackingEvent[],
  mode: ValidationMode,
  source: SchemaSource,
): Promise<Issue[]> {
  const issues: Issue[] = [];
  for (const [index, event] of events.entries()) {
    const name = event.name;
    if (typeof name != "string" || name == "pageview") continue;
    const version = typeof event.schema_version == "number" ? event.schema_version : undefined;
    const eventId = typeof event.event_id == "string" ? event.event_id : undefined;
    const issue = (code: string, member: string, detail: string, severity: Issue["severity"]): Issue => ({
      index,
      ...(eventId === undefined ? {} : { event_id: eventId }),
      code,
      pointer: `/events/${index}/${member}`,
      detail,
      severity,
    });
    const schema = await source(name, version);
    let found: { member: string; detail: string } | undefined;
    if (schema) {
      found = problem(event, schema);
    } else if (version !== undefined && (await source(name))) {
      found = { member: "schema_version", detail: "The event's schema has no version with this number." };
    } else {
      if (mode == "enforce") {
        issues.push(
          issue(
            "unknown_event",
            "name",
            "No schema is registered for this event name, and the environment's validation mode is enforce.",
            "error",
          ),
        );
      }
      continue;
    }
    if (found) {
      issues.push(
        mode == "enforce"
          ? issue("schema_violation", found.member, found.detail, "error")
          : issue("schema_warning", found.member, found.detail, "warning"),
      );
    }
  }
  return issues;
}

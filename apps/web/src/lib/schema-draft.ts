import type { ObservedProperty, PropertyType, SchemaProperty } from "@/lib/data/types";

// The event schema form's model, the suggestion of a schema from the properties a site already sends (D12), and the
// checks of contracts/openapi.yaml (`EventSchemaCreate`), which the API repeats.

export const PROPERTY_TYPES: PropertyType[] = ["string", "integer", "decimal", "boolean", "string[]", "integer[]", "decimal[]", "boolean[]"];

/** The most properties of a schema, as of an event. */
export const MAX_PROPERTIES = 50;
export const MAX_ALLOWED_VALUES = 100;
export const MAX_DESCRIPTION = 500;
export const EVENT_NAME_RE = /^[A-Za-z0-9_.:-]{1,120}$/;
export const PATH_RE = /^[A-Za-z_][A-Za-z0-9_]{0,63}(\.[A-Za-z_][A-Za-z0-9_]{0,63}){0,2}$/;

/** A property as the form edits it: allowed values as one comma-separated text. */
export interface PropertyDraft {
  path: string;
  type: PropertyType;
  required: boolean;
  allowedValues: string;
  description: string;
  /** Types seen in the events when they disagree, so the form can point them out; empty otherwise. */
  seenTypes: string[];
}

export interface SchemaDraft {
  eventName: string;
  description: string;
  properties: PropertyDraft[];
}

/** A row of the form for an existing property. */
export function toDraft(property: SchemaProperty): PropertyDraft {
  return {
    path: property.path,
    type: property.type,
    required: property.required,
    allowedValues: property.allowedValues?.join(", ") ?? "",
    description: property.description ?? "",
    seenTypes: [],
  };
}

export const emptyProperty = (): PropertyDraft => ({
  path: "",
  type: "string",
  required: false,
  allowedValues: "",
  description: "",
  seenTypes: [],
});

/**
 * The type a schema should give a property from the types seen in its values: `null` is ignored, integers and decimals
 * together are decimals (also in arrays), a single type is itself. Otherwise there is no single type: the first is
 * suggested and `conflict` is set, so the form asks to check it.
 */
export function suggestType(seen: string[]): { type: PropertyType; conflict: boolean } {
  const types = [...new Set(seen.filter((type) => type !== "null"))];
  const known = types.filter((type): type is PropertyType => (PROPERTY_TYPES as string[]).includes(type));
  if (known.length === 0) return { type: "string", conflict: false };
  if (known.length === 1) return { type: known[0], conflict: known.length !== types.length };
  const set = new Set(known);
  if (set.size === 2 && set.has("integer") && set.has("decimal")) return { type: "decimal", conflict: false };
  if (set.size === 2 && set.has("integer[]") && set.has("decimal[]")) return { type: "decimal[]", conflict: false };
  return { type: known[0], conflict: true };
}

/**
 * A schema suggested from the properties seen with an event name: every path with its suggested type, none required
 * and no allowed values, at most {@link MAX_PROPERTIES}. A path that is the start of another (`cart` and `cart.total`:
 * the event once sent `cart` as a value and later as an object) is left out, since a schema cannot have both.
 */
export function suggestProperties(observed: ObservedProperty[]): { properties: PropertyDraft[]; truncated: boolean } {
  const paths = observed.map((property) => property.path);
  const leaves = observed.filter((property) => !paths.some((other) => other.startsWith(`${property.path}.`)));
  const properties = leaves.map((property) => {
    const { type, conflict } = suggestType(property.types);
    return { ...emptyProperty(), path: property.path, type, seenTypes: conflict ? property.types : [] };
  });
  return { properties: properties.slice(0, MAX_PROPERTIES), truncated: properties.length > MAX_PROPERTIES };
}

/** The allowed values of a draft for its type: numbers for integer and decimal types, none for booleans. */
export function parseAllowedValues(draft: Pick<PropertyDraft, "type" | "allowedValues">): (string | number)[] | null {
  if (draft.type.startsWith("boolean")) return null;
  const values = draft.allowedValues
    .split(",")
    .map((value) => value.trim())
    .filter(Boolean);
  if (values.length === 0) return null;
  return draft.type.startsWith("string") ? values : values.map(Number);
}

/** What is wrong with a draft, the first problem only: the field and a message key. */
export type DraftProblem =
  | { field: "eventName"; error: "schemas.error.eventName" }
  | { field: "description"; error: "schemas.error.description" }
  | { field: "properties"; error: "schemas.error.tooMany" }
  | { field: number; error: "schemas.error.path" | "schemas.error.duplicatePath" | "schemas.error.nestedPath" | "schemas.error.allowedValues" | "schemas.error.propertyDescription" };

export function checkDraft(draft: SchemaDraft): DraftProblem | null {
  if (!EVENT_NAME_RE.test(draft.eventName.trim())) return { field: "eventName", error: "schemas.error.eventName" };
  if (draft.description.trim().length > MAX_DESCRIPTION) return { field: "description", error: "schemas.error.description" };
  if (draft.properties.length > MAX_PROPERTIES) return { field: "properties", error: "schemas.error.tooMany" };
  const paths = draft.properties.map((property) => property.path.trim());
  for (const [index, property] of draft.properties.entries()) {
    const path = paths[index];
    if (!PATH_RE.test(path)) return { field: index, error: "schemas.error.path" };
    if (paths.indexOf(path) !== index) return { field: index, error: "schemas.error.duplicatePath" };
    if (paths.some((other) => other.startsWith(`${path}.`))) return { field: index, error: "schemas.error.nestedPath" };
    const values = parseAllowedValues(property);
    if (values) {
      const integers = property.type.startsWith("integer");
      const bad = values.some((value) =>
        typeof value === "number" ? Number.isNaN(value) || (integers && !Number.isInteger(value)) : value.length > 1024,
      );
      if (bad || values.length > MAX_ALLOWED_VALUES || new Set(values).size !== values.length) {
        return { field: index, error: "schemas.error.allowedValues" };
      }
    }
    if (property.description.trim().length > MAX_DESCRIPTION) return { field: index, error: "schemas.error.propertyDescription" };
  }
  return null;
}

/** The properties as the API takes them (`PropertyDefinitionInput`). */
export function toPropertyInputs(properties: PropertyDraft[]) {
  return properties.map((property) => {
    const allowed = parseAllowedValues(property);
    const description = property.description.trim();
    return {
      path: property.path.trim(),
      type: property.type,
      required: property.required,
      ...(allowed ? { allowed_values: allowed } : {}),
      ...(description ? { description } : {}),
    };
  });
}

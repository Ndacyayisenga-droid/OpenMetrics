import { readFileSync } from "node:fs";
import { randomFillSync } from "node:crypto";
import { Ajv2020, type ErrorObject, type ValidateFunction } from "ajv/dist/2020.js";
import addFormats from "ajv-formats";

// Events as the tracking protocol sends them (contracts/tracking-protocol.schema.json), and the checks the server
// runs on them before it looks at event schemas: the JSON Schema, then the rules it cannot express, which mirror
// EventValidator in the backend.

/** A JSON value. */
export type Json = null | boolean | number | string | Json[] | { [key: string]: Json };

/** An event as it is sent: a JSON object with at least a name. */
export type TrackingEvent = { [key: string]: Json };

/** Something wrong with an event, in the shape of the server's EventIssue (contracts/problem-details.schema.json). */
export interface Issue {
  /** The event's position in its file or batch. */
  index: number;
  /** The event's event_id, if it has one. */
  event_id?: string;
  /** The reason code from contracts/reason-codes.yaml. */
  code: string;
  /** JSON Pointer to the member, from the request body: /events/{index}/... */
  pointer: string;
  /** Explanation; never the value. */
  detail: string;
  /** error: the server rejects the event; warning: it stores the event with a warning. */
  severity: "error" | "warning";
}

/** A flattened property: its type as the server names it, and its values written as the server compares them. */
export interface FlatProperty {
  /** string, integer, decimal, boolean, null, or the type followed by [] for arrays (an empty array is string[]). */
  type: string;
  /** The value, or each element of an array; numbers as {@link canonical}. */
  values: string[];
  /** Whether the value is an array. */
  array: boolean;
}

/** Events in a request: at most 100 (batch_max_events). */
export const MAX_BATCH_SIZE = 100;
/** Properties of an event after flattening, and members of one object (properties_per_event_max). */
export const MAX_PROPERTIES = 50;
/** Levels of nested property objects. */
export const MAX_DEPTH = 3;
/** Items of an array property. */
export const MAX_ARRAY_ITEMS = 50;
/** Characters of a string value; longer ones are truncated with value_truncated. */
export const MAX_STRING_CHARS = 1024;

const PROPERTY_NAME = /^[A-Za-z_][A-Za-z0-9_]{0,63}$/;
const LONG_LIMIT = 2 ** 63;

/** The tracking protocol's JSON Schema, a copy of contracts/tracking-protocol.schema.json kept next to this file. */
export function protocolSchema(): { [key: string]: unknown } {
  return JSON.parse(readFileSync(new URL("./tracking-protocol.schema.json", import.meta.url), "utf8")) as {
    [key: string]: unknown;
  };
}

let compiled: { validate: ValidateFunction; schema: { [key: string]: unknown } } | undefined;

function eventValidator() {
  if (!compiled) {
    const schema = protocolSchema();
    const ajv = new Ajv2020({ allErrors: true, strict: true, strictRequired: false, allowUnionTypes: true });
    addFormats.default(ajv);
    for (const keyword of ["x-reason-code", "x-limits", "x-version"]) ajv.addKeyword(keyword);
    ajv.addSchema(schema);
    const validate = ajv.getSchema(`${String(schema.$id)}#/$defs/Event`);
    if (!validate) throw new Error("The tracking protocol schema has no Event.");
    compiled = { validate, schema };
  }
  return compiled;
}

/** A UUIDv7, as the SDKs make them. */
export function uuidv7(now: number = Date.now()): string {
  const b = randomFillSync(new Uint8Array(16));
  for (let i = 5; i >= 0; i--) {
    b[i] = now % 256;
    now = Math.floor(now / 256);
  }
  b[6] = (b[6]! & 15) | 112;
  b[8] = (b[8]! & 63) | 128;
  let s = "";
  for (let i = 0; i < 16; i++) {
    s += (b[i]! + 256).toString(16).slice(1) + (i == 3 || i == 5 || i == 7 || i == 9 ? "-" : "");
  }
  return s;
}

function isObject(value: unknown): value is { [key: string]: Json } {
  return typeof value == "object" && value !== null && !Array.isArray(value);
}

/**
 * Reads the events of a JSON text: a tracking request ({"events": [...]}), an array of events, or one event.
 * Events without an event_id get one, as the SDKs and `openmetrics send` give them.
 *
 * @throws Error if the text is not JSON or holds something else
 */
export function parseEvents(text: string): TrackingEvent[] {
  let json: unknown;
  try {
    json = JSON.parse(text);
  } catch (error) {
    throw new Error(`not JSON: ${(error as Error).message}`);
  }
  const list = isObject(json) && Array.isArray(json.events) ? json.events : Array.isArray(json) ? json : [json];
  return list.map((event, index) => {
    if (!isObject(event)) throw new Error(`event ${index} is not a JSON object`);
    return event.event_id === undefined ? { event_id: uuidv7(), ...event } : event;
  });
}

/** Reads the events of a file; "-" reads standard input. */
export function readEvents(file: string): TrackingEvent[] {
  return parseEvents(readFileSync(file == "-" ? 0 : file, "utf8"));
}

/** Escapes a name for a JSON Pointer (RFC 6901). */
export function token(name: string): string {
  return name.replace(/~/g, "~0").replace(/\//g, "~1");
}

/**
 * Writes a number as the server compares allowed values: plain decimal notation without trailing zeros, 0 as "0"
 * (PropertyRule.canonical in the backend).
 */
export function canonical(n: number): string {
  if (n == 0) return "0";
  const text = String(n);
  const e = text.indexOf("e");
  if (e < 0) return text;
  const sign = text.startsWith("-") ? "-" : "";
  const mantissa = text.slice(sign.length, e);
  const exponent = Number(text.slice(e + 1));
  const point = mantissa.indexOf(".");
  const digits = mantissa.replace(".", "");
  const position = (point < 0 ? mantissa.length : point) + exponent;
  let plain: string;
  if (position <= 0) plain = "0." + "0".repeat(-position) + digits;
  else if (position >= digits.length) plain = digits + "0".repeat(position - digits.length);
  else plain = digits.slice(0, position) + "." + digits.slice(position);
  return sign + plain;
}

/** The reason code of a failed keyword: the x-reason-code of the nearest enclosing subschema. */
function reasonCode(schema: { [key: string]: unknown }, error: ErrorObject): string {
  if (error.keyword == "required" && error.params.missingProperty == "url") return "invalid_event_name";
  if (error.instancePath == "/revenue") return "invalid_revenue";
  if (error.keyword == "required" || error.keyword == "additionalProperties") return "invalid_event";
  const defs = schema.$defs as { [key: string]: unknown };
  // Paths inside a referenced definition start at the document, the others at Event.
  const fromRoot = error.schemaPath.startsWith("#/$defs/");
  let node: unknown = fromRoot ? schema : defs.Event;
  let code = "invalid_event";
  for (const part of error.schemaPath.replace(/^#\//, "").split("/")) {
    if (typeof node != "object" || node === null) break;
    node = (node as { [key: string]: unknown })[part.replace(/~1/g, "/").replace(/~0/g, "~")];
    if (isObject(node) && typeof node["x-reason-code"] == "string") code = node["x-reason-code"];
  }
  return code;
}

/** The members of an event in the order the server checks them; a pageview's url right after url. */
const ORDER = ["event_id", "name", "url", "pageview", "referrer", "timestamp", "schema_version", "revenue", "context"];

function rank(error: ErrorObject): number {
  if (error.keyword == "additionalProperties") return -1;
  if (error.keyword == "required" && error.params.missingProperty == "url") return ORDER.indexOf("pageview");
  const member =
    error.keyword == "required" && error.instancePath == ""
      ? String(error.params.missingProperty)
      : error.instancePath.split("/")[1];
  const index = ORDER.indexOf(member ?? "");
  return index < 0 ? ORDER.length : index;
}

function describe(error: ErrorObject): string {
  if (error.keyword == "required" && error.params.missingProperty == "url" && error.instancePath == "") {
    return "A pageview needs a url.";
  }
  const at = error.instancePath ? error.instancePath.slice(1).replace(/\//g, ".") : "the event";
  if (error.instancePath == "/revenue") return "revenue must be an object with exactly amount and currency.";
  if (error.keyword == "required") return `${at} needs ${String(error.params.missingProperty)}.`;
  if (error.keyword == "additionalProperties") {
    return `Unknown member ${String(error.params.additionalProperty)}. An event has only event_id, name, url, referrer, timestamp, schema_version, revenue, properties and context.`;
  }
  return `${at} ${error.message ?? "is invalid"}.`;
}

/**
 * Checks events against the tracking protocol as the server does before it looks at schemas: the JSON Schema, a
 * batch of at most 100 events, and per event the property rules (names, at most 3 levels, arrays of one scalar type,
 * at most 50 properties, 64-bit integers, revenue decimals). Returns one error per rejected event, the first the
 * server would find, and value_truncated warnings.
 */
export function checkProtocol(events: TrackingEvent[]): Issue[] {
  const issues: Issue[] = [];
  events.forEach((event, index) => issues.push(...checkEvent(event, index)));
  return issues;
}

/** The protocol issues of one event at its index. */
export function checkEvent(event: TrackingEvent, index: number): Issue[] {
  const { validate, schema } = eventValidator();
  const eventId = typeof event.event_id == "string" ? event.event_id : undefined;
  const issue = (code: string, member: string, detail: string, severity: Issue["severity"] = "error"): Issue => ({
    index,
    ...(eventId === undefined ? {} : { event_id: eventId }),
    code,
    pointer: `/events/${index}${member}`,
    detail,
    severity,
  });
  const { properties, ...rest } = event;
  if (!validate(rest)) {
    const errors = validate.errors ?? [];
    // The first member in the server's order, and its deepest failure, which names it best. Ajv lists the failures
    // of anyOf, oneOf and if branches before the keyword itself, and the sort keeps that order.
    const first = [...errors].sort(
      (a, b) => rank(a) - rank(b) || b.instancePath.split("/").length - a.instancePath.split("/").length,
    )[0];
    if (first) {
      const pointer =
        first.instancePath == "/revenue"
          ? "/revenue"
          : first.keyword == "additionalProperties"
            ? `${first.instancePath}/${token(String(first.params.additionalProperty))}`
            : first.keyword == "required"
              ? `${first.instancePath}/${token(String(first.params.missingProperty))}`
              : first.instancePath;
      return [issue(reasonCode(schema, first), pointer, describe(first))];
    }
  }
  const amount = isObject(event.revenue) ? event.revenue.amount : undefined;
  if (typeof amount == "number" && (String(amount).split(".")[1]?.length ?? 0) > 4) {
    return [issue("invalid_revenue", "/revenue/amount", "amount must be a decimal with at most 4 decimal places.")];
  }
  if (properties === undefined) return [];
  const flat = flatten(properties);
  if ("code" in flat) return [issue(flat.code, flat.member, flat.detail)];
  return flat.truncated.map((member) =>
    issue("value_truncated", member, `The value is cut to ${MAX_STRING_CHARS} characters.`, "warning"),
  );
}

type Rejection = { code: string; member: string; detail: string };

/**
 * Flattens an event's properties to dotted paths as the server does (EventValidator.flatten), or tells the first
 * rule they break.
 */
export function flatten(properties: Json): { paths: Map<string, FlatProperty>; truncated: string[] } | Rejection {
  if (!isObject(properties))
    return { code: "invalid_event", member: "/properties", detail: "properties must be an object." };
  const paths = new Map<string, FlatProperty>();
  const truncated: string[] = [];
  const walk = (object: { [key: string]: Json }, prefix: string, at: string, depth: number): Rejection | undefined => {
    if (Object.keys(object).length > MAX_PROPERTIES) {
      return {
        code: "property_limit_exceeded",
        member: at,
        detail: `An event has at most ${MAX_PROPERTIES} properties.`,
      };
    }
    for (const [name, value] of Object.entries(object)) {
      const memberAt = `${at}/${token(name)}`;
      if (!PROPERTY_NAME.test(name)) {
        return {
          code: "invalid_property_name",
          member: memberAt,
          detail: "A property name is 1 to 64 characters: a letter or _, then letters, digits and _.",
        };
      }
      const path = prefix + name;
      if (isObject(value)) {
        if (depth == MAX_DEPTH) {
          return { code: "nesting_too_deep", member: memberAt, detail: `Properties nest at most ${MAX_DEPTH} levels.` };
        }
        const nested = walk(value, `${path}.`, memberAt, depth + 1);
        if (nested) return nested;
        continue;
      }
      if (Array.isArray(value)) {
        const array = flattenArray(value, memberAt, truncated);
        if ("code" in array) return array;
        paths.set(path, array);
      } else if (typeof value == "string") {
        if ([...value].length > MAX_STRING_CHARS) truncated.push(memberAt);
        paths.set(path, { type: "string", values: [[...value].slice(0, MAX_STRING_CHARS).join("")], array: false });
      } else if (typeof value == "number") {
        if (Number.isInteger(value) && Math.abs(value) >= LONG_LIMIT) {
          return {
            code: "number_out_of_range",
            member: memberAt,
            detail: "Integers must fit in a signed 64-bit integer, and numbers in a double.",
          };
        }
        paths.set(path, {
          type: Number.isInteger(value) ? "integer" : "decimal",
          values: [canonical(value)],
          array: false,
        });
      } else if (typeof value == "boolean") {
        paths.set(path, { type: "boolean", values: [String(value)], array: false });
      } else {
        paths.set(path, { type: "null", values: [], array: false });
      }
      if (paths.size > MAX_PROPERTIES) {
        return {
          code: "property_limit_exceeded",
          member: "/properties",
          detail: `An event has at most ${MAX_PROPERTIES} properties after flattening.`,
        };
      }
    }
    return undefined;
  };
  const rejection = walk(properties, "", "/properties", 1);
  return rejection ?? { paths, truncated };
}

function flattenArray(array: Json[], at: string, truncated: string[]): FlatProperty | Rejection {
  const rejection: Rejection = {
    code: "invalid_array",
    member: at,
    detail: `An array has at most ${MAX_ARRAY_ITEMS} items, all strings, all numbers or all booleans.`,
  };
  if (array.length > MAX_ARRAY_ITEMS) return rejection;
  let type = "string[]";
  const values: string[] = [];
  for (const [i, item] of array.entries()) {
    const first = array[0];
    if (typeof item == "string" && typeof first == "string") {
      if ([...item].length > MAX_STRING_CHARS) truncated.push(`${at}/${i}`);
      values.push([...item].slice(0, MAX_STRING_CHARS).join(""));
    } else if (typeof item == "number" && typeof first == "number") {
      if (Number.isInteger(item) && Math.abs(item) >= LONG_LIMIT) return { ...rejection, member: `${at}/${i}` };
      values.push(canonical(item));
      type = Number.isInteger(item) && type != "decimal[]" ? "integer[]" : "decimal[]";
    } else if (typeof item == "boolean" && typeof first == "boolean") {
      values.push(String(item));
      type = "boolean[]";
    } else {
      return { ...rejection, member: `${at}/${i}` };
    }
  }
  return { type, values, array: true };
}

import { describe, expect, it } from "vitest";
import type { TrackingEvent } from "../src/events.js";
import { checkSchemas, type EventSchema, type PropertyDefinition, type SchemaSource } from "../src/schemas.js";

// The same cases as SchemaValidationTests in the backend, so the CLI decides as the server does.

const ID = "0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e";

function rule(
  path: string,
  type: PropertyDefinition["type"],
  required: boolean,
  allowed: (string | number)[] | null = null,
): PropertyDefinition {
  return { path, type, required, allowed_values: allowed, description: null };
}

function schema(event_name: string, version: number, ...properties: PropertyDefinition[]): EventSchema {
  return { event_name, version, description: null, properties, created_at: "2026-12-26T10:00:00Z" };
}

/** A source of schemas, latest last, that counts its calls. */
function source(...schemas: EventSchema[]): SchemaSource & { calls: string[] } {
  const calls: string[] = [];
  const find = async (name: string, version?: number) => {
    calls.push(`${name}@${version ?? "latest"}`);
    const versions = schemas.filter((s) => s.event_name == name);
    return version === undefined ? versions[versions.length - 1] : versions.find((s) => s.version == version);
  };
  return Object.assign(find, { calls });
}

function signup(properties: string, extra: Partial<TrackingEvent> = {}): TrackingEvent {
  return {
    event_id: ID,
    name: "signup",
    properties: JSON.parse(properties) as TrackingEvent,
    ...extra,
  } as TrackingEvent;
}

async function check(events: TrackingEvent[], mode: "warn" | "enforce", ...schemas: EventSchema[]) {
  return (await checkSchemas(events, mode, source(...schemas))).map((issue) => [
    issue.severity,
    issue.code,
    issue.pointer,
    issue.detail,
  ]);
}

describe("checkSchemas", () => {
  it("warns about an event that breaks its schema in warn mode", async () => {
    expect(await check([signup("{}")], "warn", schema("signup", 2, rule("plan", "string", true)))).toEqual([
      ["warning", "schema_warning", "/events/0/properties/plan", "The property plan is required by schema version 2."],
    ]);
  });

  it("rejects an event that breaks its schema in enforce mode", async () => {
    expect(await check([signup("{}")], "enforce", schema("signup", 2, rule("plan", "string", true)))).toEqual([
      ["error", "schema_violation", "/events/0/properties/plan", "The property plan is required by schema version 2."],
    ]);
  });

  it("passes an event that matches its schema", async () => {
    for (const mode of ["warn", "enforce"] as const) {
      expect(await check([signup('{"plan":"pro"}')], mode, schema("signup", 1, rule("plan", "string", true)))).toEqual(
        [],
      );
    }
  });

  it("rejects an event without a schema only in enforce mode", async () => {
    expect(await check([signup("{}")], "warn")).toEqual([]);
    expect(await check([{ event_id: ID, name: "other" }, signup("{}")], "enforce", schema("signup", 1))).toEqual([
      [
        "error",
        "unknown_event",
        "/events/0/name",
        "No schema is registered for this event name, and the environment's validation mode is enforce.",
      ],
    ]);
  });

  it("never checks pageviews", async () => {
    const pageview = { event_id: ID, name: "pageview", url: "https://example.com/" };
    expect(await check([pageview], "enforce", schema("pageview", 1, rule("plan", "string", true)))).toEqual([]);
    expect(await check([pageview], "enforce")).toEqual([]);
  });

  it("checks the latest version when the event sends none, else the version it sends", async () => {
    const versions = [schema("signup", 1), schema("signup", 2, rule("plan", "string", true))];
    expect(await check([signup("{}")], "enforce", ...versions)).toHaveLength(1);
    expect(await check([signup("{}", { schema_version: 1 })], "enforce", ...versions)).toEqual([]);
    expect(await check([signup("{}", { schema_version: 2 })], "enforce", ...versions)).toHaveLength(1);
  });

  it("treats a version that does not exist as a broken schema", async () => {
    expect(await check([signup("{}", { schema_version: 3 })], "warn", schema("signup", 1))).toEqual([
      ["warning", "schema_warning", "/events/0/schema_version", "The event's schema has no version with this number."],
    ]);
  });

  it("treats a version of an event without schema as an unknown event", async () => {
    expect(await check([signup("{}", { schema_version: 3 })], "enforce")).toEqual([
      expect.arrayContaining(["unknown_event"]),
    ]);
    expect(await check([signup("{}", { schema_version: 3 })], "warn")).toEqual([]);
  });

  it("allows an optional property to be missing or null, and treats null as missing for a required one", async () => {
    const optional = schema("signup", 1, rule("coupon", "string", false));
    expect(await check([signup("{}"), signup('{"coupon":null}')], "enforce", optional)).toEqual([]);
    expect(
      await check([signup('{"plan":null}')], "enforce", schema("signup", 1, rule("plan", "string", true))),
    ).toEqual([
      ["error", "schema_violation", "/events/0/properties/plan", "The property plan is required by schema version 1."],
    ]);
  });

  it("points to a nested property with slashes", async () => {
    expect(
      await check(
        [{ ...signup('{"cart":{"total":"x"}}'), event_id: ID }],
        "enforce",
        schema("signup", 1, rule("cart.total", "decimal", true)),
      ),
    ).toEqual([
      [
        "error",
        "schema_violation",
        "/events/0/properties/cart/total",
        "The property cart.total must be of type decimal (schema version 1).",
      ],
    ]);
  });

  it.each<[PropertyDefinition["type"], string, boolean]>([
    ["string", '"pro"', true],
    ["string", "1", false],
    ["integer", "3", true],
    ["integer", "3.0", true],
    ["integer", "3.5", false],
    ["integer", '"3"', false],
    ["decimal", "3", true],
    ["decimal", "3.5", true],
    ["decimal", "true", false],
    ["boolean", "false", true],
    ["boolean", '"false"', false],
    ["string[]", '["a","b"]', true],
    ["string[]", '"a"', false],
    ["string[]", "[1]", false],
    ["integer[]", "[1,2]", true],
    ["integer[]", "[1,2.5]", false],
    ["decimal[]", "[1,2]", true],
    ["decimal[]", "[1.5]", true],
    ["boolean[]", "[true]", true],
    ["boolean[]", "[]", true],
    ["integer[]", "[]", true],
    ["string", "[]", false],
    ["integer", "[1]", false],
  ])("checks %s against %s: %s", async (type, value, matches) => {
    expect(
      await check([signup(`{"value":${value}}`)], "enforce", schema("signup", 1, rule("value", type, true))),
    ).toHaveLength(matches ? 0 : 1);
  });

  it.each<[PropertyDefinition["type"], string, boolean]>([
    ["string", '"pro"', true],
    ["string", '"enterprise"', false],
    ["string", '"Pro"', false],
    ["integer", "2", true],
    ["integer", "2.0", true],
    ["integer", "3", false],
    ["decimal", "1.5", true],
    ["decimal", "1.50", true],
    ["decimal", "2", true],
    ["decimal", "0.1", true],
    ["decimal", "1.25", false],
    ["string[]", '["pro","free"]', true],
    ["string[]", '["pro","other"]', false],
    ["integer[]", "[2,2]", true],
    ["decimal[]", "[0.1,2]", true],
    ["decimal[]", "[0.1,3]", false],
    ["string[]", "[]", true],
  ])("checks the allowed values of %s against %s: %s", async (type, value, allowed) => {
    // The API returns allowed numbers as JSON numbers.
    const values = type.startsWith("string") ? ["pro", "free"] : type.startsWith("integer") ? [1, 2] : [0.1, 1.5, 2.0];
    const issues = await check(
      [signup(`{"value":${value}}`)],
      "enforce",
      schema("signup", 1, rule("value", type, true, values)),
    );
    expect(issues).toEqual(
      allowed ? [] : [expect.arrayContaining(["The property value has a value that schema version 1 does not allow."])],
    );
  });

  it("compares large integers exactly as far as JSON numbers carry them", async () => {
    const id = schema("signup", 1, rule("id", "integer", true, [9007199254740991]));
    expect(await check([signup('{"id":9007199254740991}')], "enforce", id)).toEqual([]);
    expect(await check([signup('{"id":9007199254740990}')], "enforce", id)).toHaveLength(1);
  });

  it("compares allowed numbers written in exponent notation by JavaScript", async () => {
    const tiny = schema("signup", 1, rule("rate", "decimal", true, [1e-7, 1e21]));
    expect(
      await check([signup('{"rate":0.0000001}'), signup('{"rate":1000000000000000000000}')], "enforce", tiny),
    ).toEqual([]);
    expect(await check([signup('{"rate":0.000001}')], "enforce", tiny)).toHaveLength(1);
  });

  it("allows properties the schema does not declare", async () => {
    expect(
      await check([signup('{"plan":"pro","extra":1}')], "enforce", schema("signup", 1, rule("plan", "string", true))),
    ).toEqual([]);
  });

  it("reports the first broken property by path", async () => {
    const both = schema("signup", 1, rule("b", "integer", true), rule("a", "string", true));
    expect(await check([signup("{}")], "enforce", both)).toEqual([expect.arrayContaining(["/events/0/properties/a"])]);
    expect(await check([signup('{"a":1}')], "enforce", both)).toEqual([
      expect.arrayContaining(["The property a must be of type string (schema version 1)."]),
    ]);
  });

  it("accepts an event without properties for a schema without properties", async () => {
    expect(await check([{ event_id: ID, name: "signup" }], "enforce", schema("signup", 1))).toEqual([]);
  });

  it("carries the index and event_id of every event", async () => {
    const issues = await checkSchemas(
      [signup('{"plan":"pro"}'), signup("{}")],
      "enforce",
      source(schema("signup", 1, rule("plan", "string", true))),
    );
    expect(issues).toEqual([expect.objectContaining({ index: 1, event_id: ID, pointer: "/events/1/properties/plan" })]);
  });
});

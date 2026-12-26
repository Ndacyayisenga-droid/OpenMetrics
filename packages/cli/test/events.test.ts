import { readFileSync } from "node:fs";
import { join } from "node:path";
import { describe, expect, it } from "vitest";
import {
  canonical,
  checkEvent,
  checkProtocol,
  flatten,
  parseEvents,
  protocolSchema,
  token,
  uuidv7,
  type TrackingEvent,
} from "../src/events.js";

const ID = "0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e";

function codes(event: TrackingEvent): [string, string, string][] {
  return checkEvent(event, 0).map((issue) => [issue.severity, issue.code, issue.pointer]);
}

describe("protocol schema", () => {
  it("is the same as the contract's", () => {
    const contract = readFileSync(
      join(import.meta.dirname, "../../../contracts/tracking-protocol.schema.json"),
      "utf8",
    );
    expect(protocolSchema()).toEqual(JSON.parse(contract));
  });
});

describe("parseEvents", () => {
  it("reads a tracking request, an array of events and one event", () => {
    expect(parseEvents(`{"events":[{"event_id":"${ID}","name":"a"}]}`)).toEqual([{ event_id: ID, name: "a" }]);
    expect(parseEvents(`[{"event_id":"${ID}","name":"a"},{"event_id":"${ID}","name":"b"}]`)).toHaveLength(2);
    expect(parseEvents(`{"event_id":"${ID}","name":"a"}`)).toEqual([{ event_id: ID, name: "a" }]);
  });

  it("gives events without event_id a UUIDv7 and keeps the others", () => {
    const [event] = parseEvents(`{"name":"a","event_id":null}`);
    expect(event?.event_id).toBeNull();
    const [filled, other] = parseEvents(`[{"name":"a"},{"name":"b"}]`);
    expect(filled?.event_id).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
    expect(filled?.event_id).not.toEqual(other?.event_id);
  });

  it("refuses what is not JSON or not an object", () => {
    expect(() => parseEvents("{")).toThrow(/not JSON/);
    expect(() => parseEvents("[1]")).toThrow("event 0 is not a JSON object");
    expect(() => parseEvents(`{"events":[{"name":"a"},"b"]}`)).toThrow("event 1 is not a JSON object");
  });
});

describe("uuidv7", () => {
  it("writes the time in the first 48 bits", () => {
    expect(uuidv7(0x0193b9e26c1d).slice(0, 13)).toBe("0193b9e2-6c1d");
  });
});

describe("canonical", () => {
  it.each([
    [0, "0"],
    [-0, "0"],
    [1, "1"],
    [1.5, "1.5"],
    [-2.25, "-2.25"],
    [1e21, "1000000000000000000000"],
    [1.5e22, "15000000000000000000000"],
    [1e-7, "0.0000001"],
    [-1.25e-8, "-0.0000000125"],
    [123456789012, "123456789012"],
  ])("writes %d as %s", (value, text) => {
    expect(canonical(value)).toBe(text);
  });
});

describe("token", () => {
  it("escapes ~ and /", () => {
    expect(token("a/b~c")).toBe("a~1b~0c");
  });
});

describe("checkEvent", () => {
  it("accepts a valid event", () => {
    expect(
      codes({
        event_id: ID,
        name: "checkout.completed",
        url: "https://shop.example.com/done",
        referrer: "https://example.com/",
        timestamp: "2026-12-26T10:00:00Z",
        schema_version: 2,
        revenue: { amount: "49.99", currency: "EUR" },
        context: { ip: "203.0.113.7", user_agent: "Mozilla/5.0" },
        properties: {
          plan: "pro",
          seats: 3,
          cart: { total: 49.99, items: { count: 2 } },
          tags: ["a", "b"],
          gift: false,
          note: null,
        },
      }),
    ).toEqual([]);
  });

  it.each<[string, TrackingEvent, string, string]>([
    ["an unknown member", { event_id: ID, name: "a", environment: "prod" }, "invalid_event", "/events/0/environment"],
    ["no event_id", { name: "a" }, "invalid_event", "/events/0/event_id"],
    [
      "an event_id that is no UUIDv7",
      { event_id: "0193b9e2-6c1d-4c4a-9f2e-6a1d2b3c4d5e", name: "a" },
      "invalid_event_id",
      "/events/0/event_id",
    ],
    ["no name", { event_id: ID }, "invalid_event", "/events/0/name"],
    ["a name with a space", { event_id: ID, name: "sign up" }, "invalid_event_name", "/events/0/name"],
    ["a name of 121 characters", { event_id: ID, name: "a".repeat(121) }, "invalid_event_name", "/events/0/name"],
    ["a pageview without url", { event_id: ID, name: "pageview" }, "invalid_event_name", "/events/0/url"],
    ["an ftp url", { event_id: ID, name: "a", url: "ftp://example.com/" }, "invalid_event", "/events/0/url"],
    [
      "a timestamp without zone",
      { event_id: ID, name: "a", timestamp: "2026-12-26T10:00:00" },
      "invalid_event",
      "/events/0/timestamp",
    ],
    ["schema_version 0", { event_id: ID, name: "a", schema_version: 0 }, "invalid_event", "/events/0/schema_version"],
    [
      "a lower-case currency",
      { event_id: ID, name: "a", revenue: { amount: "1", currency: "eur" } },
      "invalid_revenue",
      "/events/0/revenue/currency",
    ],
    [
      "an amount with 5 decimals",
      { event_id: ID, name: "a", revenue: { amount: "1.00001", currency: "EUR" } },
      "invalid_revenue",
      "/events/0/revenue/amount",
    ],
    [
      "a number amount with 5 decimals",
      { event_id: ID, name: "a", revenue: { amount: 1.00001, currency: "EUR" } },
      "invalid_revenue",
      "/events/0/revenue/amount",
    ],
    [
      "revenue without currency",
      { event_id: ID, name: "a", revenue: { amount: "1" } },
      "invalid_revenue",
      "/events/0/revenue",
    ],
    [
      "revenue with a third member",
      { event_id: ID, name: "a", revenue: { amount: "1", currency: "EUR", tax: "0" } },
      "invalid_revenue",
      "/events/0/revenue",
    ],
    ["revenue that is a number", { event_id: ID, name: "a", revenue: 5 }, "invalid_revenue", "/events/0/revenue"],
    [
      "an amount that is true",
      { event_id: ID, name: "a", revenue: { amount: true, currency: "EUR" } },
      "invalid_revenue",
      "/events/0/revenue/amount",
    ],
    [
      "an unknown context member",
      { event_id: ID, name: "a", context: { ip: "203.0.113.7", os: "x" } },
      "invalid_event",
      "/events/0/context/os",
    ],
    [
      "a context ip that is no address",
      { event_id: ID, name: "a", context: { ip: "nope" } },
      "invalid_event",
      "/events/0/context/ip",
    ],
    [
      "properties that are an array",
      { event_id: ID, name: "a", properties: [] },
      "invalid_event",
      "/events/0/properties",
    ],
    [
      "a property name with a dot",
      { event_id: ID, name: "a", properties: { "a.b": 1 } },
      "invalid_property_name",
      "/events/0/properties/a.b",
    ],
    [
      "a property name with a slash",
      { event_id: ID, name: "a", properties: { "a/b": 1 } },
      "invalid_property_name",
      "/events/0/properties/a~1b",
    ],
    [
      "a fourth level",
      { event_id: ID, name: "a", properties: { a: { b: { c: { d: 1 } } } } },
      "nesting_too_deep",
      "/events/0/properties/a/b/c",
    ],
    [
      "a mixed array",
      { event_id: ID, name: "a", properties: { a: [1, "1"] } },
      "invalid_array",
      "/events/0/properties/a/1",
    ],
    [
      "a mixed array of a string first",
      { event_id: ID, name: "a", properties: { a: ["1", 1] } },
      "invalid_array",
      "/events/0/properties/a/1",
    ],
    [
      "a mixed array of a boolean first",
      { event_id: ID, name: "a", properties: { a: [true, 1] } },
      "invalid_array",
      "/events/0/properties/a/1",
    ],
    [
      "an array of objects",
      { event_id: ID, name: "a", properties: { a: [{}] } },
      "invalid_array",
      "/events/0/properties/a/0",
    ],
    [
      "an array of 51 items",
      { event_id: ID, name: "a", properties: { a: Array(51).fill(1) } },
      "invalid_array",
      "/events/0/properties/a",
    ],
    [
      "an integer beyond 64 bits",
      { event_id: ID, name: "a", properties: { a: 2 ** 63 } },
      "number_out_of_range",
      "/events/0/properties/a",
    ],
    [
      "an array integer beyond 64 bits",
      { event_id: ID, name: "a", properties: { a: [1, -(2 ** 63)] } },
      "invalid_array",
      "/events/0/properties/a/1",
    ],
  ])("rejects %s", (_, event, code, pointer) => {
    expect(codes(event)).toEqual([["error", code, pointer]]);
  });

  it("checks the members in the server's order", () => {
    expect(codes({ name: "a b", event_id: "x", extra: 1 })).toEqual([["error", "invalid_event", "/events/0/extra"]]);
    expect(codes({ name: "a b", event_id: "x" })).toEqual([["error", "invalid_event_id", "/events/0/event_id"]]);
    expect(codes({ event_id: ID, name: "pageview", url: "x" })).toEqual([["error", "invalid_event", "/events/0/url"]]);
    expect(codes({ event_id: ID, name: "a", timestamp: "x", revenue: { amount: "x", currency: "EUR" } })).toEqual([
      ["error", "invalid_event", "/events/0/timestamp"],
    ]);
  });

  it("counts at most 50 properties after flattening and 50 members per object", () => {
    const fifty = Object.fromEntries(Array.from({ length: 50 }, (_, i) => [`p${i}`, i]));
    expect(codes({ event_id: ID, name: "a", properties: fifty })).toEqual([]);
    expect(codes({ event_id: ID, name: "a", properties: { ...fifty, extra: 1 } })).toEqual([
      ["error", "property_limit_exceeded", "/events/0/properties"],
    ]);
    const nested = {
      a: Object.fromEntries(Array.from({ length: 30 }, (_, i) => [`p${i}`, i])),
      ...Object.fromEntries(Array.from({ length: 21 }, (_, i) => [`q${i}`, i])),
    };
    expect(codes({ event_id: ID, name: "a", properties: nested })).toEqual([
      ["error", "property_limit_exceeded", "/events/0/properties"],
    ]);
    const wide = { a: Object.fromEntries(Array.from({ length: 51 }, (_, i) => [`p${i}`, i])) };
    expect(codes({ event_id: ID, name: "a", properties: wide })).toEqual([
      ["error", "property_limit_exceeded", "/events/0/properties/a"],
    ]);
  });

  it("warns about strings over 1,024 characters, counted by code points", () => {
    expect(codes({ event_id: ID, name: "a", properties: { a: "é".repeat(1024), b: "😀".repeat(1024) } })).toEqual([]);
    expect(
      codes({ event_id: ID, name: "a", properties: { a: "x".repeat(1025), b: ["y", "😀".repeat(1025)] } }),
    ).toEqual([
      ["warning", "value_truncated", "/events/0/properties/a"],
      ["warning", "value_truncated", "/events/0/properties/b/1"],
    ]);
  });

  it("carries the index and the event_id", () => {
    expect(
      checkProtocol([
        { event_id: ID, name: "a" },
        { event_id: ID, name: "a b" },
      ]),
    ).toEqual([expect.objectContaining({ index: 1, event_id: ID, pointer: "/events/1/name" })]);
    expect(checkProtocol([{ name: "a" }])[0]).not.toHaveProperty("event_id");
  });
});

describe("flatten", () => {
  it("types values as the server does", () => {
    const flat = flatten({
      s: "x",
      i: 3,
      whole: 3.0,
      d: 2.5,
      b: true,
      n: null,
      empty: [],
      ints: [1, 2],
      mixed: [1, 2.5, 3],
      decimals: [2.5, 1],
      bools: [true],
      strings: ["a"],
      cart: { items: { count: 2 } },
    });
    expect(
      "paths" in flat &&
        Object.fromEntries([...flat.paths].map(([path, value]) => [path, [value.type, ...value.values]])),
    ).toEqual({
      s: ["string", "x"],
      i: ["integer", "3"],
      whole: ["integer", "3"],
      d: ["decimal", "2.5"],
      b: ["boolean", "true"],
      n: ["null"],
      empty: ["string[]"],
      ints: ["integer[]", "1", "2"],
      mixed: ["decimal[]", "1", "2.5", "3"],
      decimals: ["decimal[]", "2.5", "1"],
      bools: ["boolean[]", "true"],
      strings: ["string[]", "a"],
      "cart.items.count": ["integer", "2"],
    });
  });
});

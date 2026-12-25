import { describe, expect, it } from "vitest";
import { payloadEvents, playgroundCode, playgroundTemplate, refreshEventIds, toTrackingResponse } from "@/lib/playground";
import { UUID_V7 } from "@/lib/uuidv7";

const ID = "0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e";
const API = "https://api.example.com";
const KEY = "om_pk_test";

describe("playgroundTemplate", () => {
  it.each([
    ["custom", { name: "signup", properties: { plan: "pro", seats: 3 } }],
    ["purchase", { name: "purchase", properties: { order: "1042" }, revenue: { amount: "49.99", currency: "EUR" } }],
    ["pageview", { name: "pageview", url: "https://shop.example.com/pricing", referrer: "https://www.google.com/" }],
  ] as const)("starts the %s template with a fresh event_id", (template, expected) => {
    // WHEN
    const body = JSON.parse(playgroundTemplate(template, "shop.example.com"));

    // THEN
    expect(Object.keys(body)).toEqual(["events"]);
    expect(body.events).toHaveLength(1);
    const { event_id, ...event } = body.events[0];
    expect(event_id).toMatch(UUID_V7);
    expect(event).toEqual(expected);
  });

  it("puts the page view on a concrete host for a wildcard hostname, and on example.com without one", () => {
    expect(JSON.parse(playgroundTemplate("pageview", "*.example.org")).events[0].url).toBe("https://www.example.org/pricing");
    expect(JSON.parse(playgroundTemplate("pageview", undefined)).events[0].url).toBe("https://example.com/pricing");
  });

  it("is indented JSON", () => {
    expect(playgroundTemplate("custom", undefined)).toMatch(/^\{\n {2}"events": \[\n {4}\{/);
  });
});

describe("refreshEventIds", () => {
  it("replaces every valid event_id and nothing else of the text", () => {
    // GIVEN
    const body = `{"events":[{"event_id": "${ID}","name":"a","properties":{"big":9223372036854775808}},{"event_id":"${ID.toUpperCase()}","name":"b"}]}`;

    // WHEN
    const refreshed = refreshEventIds(body);

    // THEN
    const ids = [...refreshed.matchAll(/"event_id":\s*"([^"]*)"/g)].map((match) => match[1]);
    expect(ids).toHaveLength(2);
    ids.forEach((id) => {
      expect(id).toMatch(UUID_V7);
      expect(id).not.toBe(ID);
    });
    expect(ids[0]).not.toBe(ids[1]?.toLowerCase());
    expect(refreshed.replace(/"event_id":\s*"[^"]*"/g, "")).toBe(body.replace(/"event_id":\s*"[^"]*"/g, ""));
    expect(refreshed).toContain("9223372036854775808");
    expect(refreshed).toContain(`"event_id": "`);
  });

  it("keeps a malformed or missing event_id, which is sent to see its reason code", () => {
    const body = `{"events":[{"event_id":"9b2e4c1a-3f5d-4a6b-8c7d-1e2f3a4b5c6d","name":"a"},{"event_id":"","name":"b"},{"name":"c"}]}`;
    expect(refreshEventIds(body)).toBe(body);
  });

  it("leaves text that is not JSON as it is, apart from valid ids", () => {
    expect(refreshEventIds("not json")).toBe("not json");
    expect(refreshEventIds(`{"event_id":"${ID}"`)).not.toContain(ID);
  });
});

describe("payloadEvents", () => {
  it("returns the events of a request body", () => {
    expect(payloadEvents(`{"events":[{"name":"a"},{"name":"b"}]}`)).toEqual([{ name: "a" }, { name: "b" }]);
  });

  it.each([
    ["no JSON", "{"],
    ["no object", "[]"],
    ["no events", `{"event":[]}`],
    ["events not an array", `{"events":{}}`],
    ["no event", `{"events":[]}`],
    ["an event that is no object", `{"events":[{"name":"a"},"b"]}`],
    ["an array event", `{"events":[["a"]]}`],
    ["null", "null"],
  ])("returns null for %s", (_, body) => {
    expect(payloadEvents(body)).toBeNull();
  });
});

describe("playgroundCode", () => {
  const body = JSON.stringify({
    events: [
      { event_id: ID, name: "signup", properties: { plan: "pro" } },
      { event_id: ID, name: "pageview", url: "https://example.com/" },
      { event_id: ID, name: "purchase", revenue: { amount: "9.50", currency: "EUR" } },
      { event_id: ID, name: "ping" },
    ],
  });

  it("calls the tracker for custom events and leaves page views to the script", () => {
    // WHEN
    const tracker = playgroundCode(body, API, KEY)?.find((snippet) => snippet.id === "tracker");

    // THEN
    expect(tracker?.label).toBe("JavaScript");
    expect(tracker?.code).toBe(
      [
        "// The script adds event_id and the page's url to every event.",
        'window.openmetrics.track("signup", {\n  "plan": "pro"\n});',
        "// pageview: the script sends it on every page load and single-page-app navigation.",
        'window.openmetrics.track("purchase", {}, { revenue: {"amount":"9.50", "currency":"EUR"} });',
        'window.openmetrics.track("ping");',
      ].join("\n"),
    );
  });

  it("sends the body with curl and the tracking key, quoted for the shell", () => {
    // GIVEN
    const quoted = JSON.stringify({ events: [{ event_id: ID, name: "it's" }] });

    // WHEN
    const curl = playgroundCode(quoted, API, KEY)?.find((snippet) => snippet.id === "curl");

    // THEN
    expect(curl?.label).toBe("cURL");
    expect(curl?.code).toBe(
      [
        `curl -X POST "${API}/t/v1/events?key=${KEY}" \\`,
        `  -H "Content-Type: application/json" \\`,
        `  --data '{\n  "events": [\n    {\n      "event_id": "${ID}",\n      "name": "it'\\''s"\n    }\n  ]\n}'`,
      ].join("\n"),
    );
  });

  it("sends the body from Node.js with a secret API key and the tracking key", () => {
    // WHEN
    const node = playgroundCode(JSON.stringify({ events: [{ event_id: ID, name: "ping" }] }), API, KEY)?.find(
      (snippet) => snippet.id === "node",
    );

    // THEN
    expect(node?.label).toBe("Node.js");
    expect(node?.code).toContain(`const response = await fetch("${API}/t/v1/events", {`);
    expect(node?.code).toContain("Authorization: `Bearer ${process.env.OPENMETRICS_API_KEY}`,");
    expect(node?.code).toContain(`"X-OM-Key": "${KEY}",`);
    expect(node?.code).toContain(`  body: JSON.stringify({\n    "events": [\n      {\n        "event_id": "${ID}",`);
    expect(node?.code).toContain("console.log(response.status, await response.json());");
  });

  it("has no code for a body without events", () => {
    expect(playgroundCode("{", API, KEY)).toBeNull();
  });

  it("names an event without a string name with an empty string", () => {
    const tracker = playgroundCode(`{"events":[{"name":3}]}`, API, KEY)?.[0];
    expect(tracker?.code.split("\n")[1]).toBe('window.openmetrics.track("");');
  });
});

describe("toTrackingResponse", () => {
  const issue = { index: 1, event_id: ID, code: "invalid_event_name", pointer: "/events/1/name", detail: "Bad name." };

  it("reads a 202 with its accepted, rejected and warned events", () => {
    // WHEN
    const response = toTrackingResponse(202, {
      accepted: 2,
      rejected: [issue],
      warnings: [{ index: 0, code: "value_truncated" }],
    });

    // THEN
    expect(response).toEqual({
      status: 202,
      code: null,
      title: null,
      detail: null,
      requestId: null,
      accepted: 2,
      rejected: [{ index: 1, eventId: ID, code: "invalid_event_name", pointer: "/events/1/name", detail: "Bad name." }],
      warnings: [{ index: 0, eventId: null, code: "value_truncated", pointer: null, detail: null }],
    });
  });

  it("reads problem details with their reason code and rejected events", () => {
    // WHEN
    const response = toTrackingResponse(422, {
      code: "events_rejected",
      title: "No event was accepted",
      detail: "Every event was rejected.",
      request_id: "req-1",
      accepted: 0,
      rejected: [issue],
      warnings: [],
    });

    // THEN
    expect(response).toMatchObject({
      status: 422,
      code: "events_rejected",
      title: "No event was accepted",
      detail: "Every event was rejected.",
      requestId: "req-1",
      accepted: 0,
      rejected: [{ code: "invalid_event_name" }],
      warnings: [],
    });
  });

  it("keeps what it can of an unexpected body", () => {
    expect(toTrackingResponse(502, undefined)).toEqual({
      status: 502,
      code: null,
      title: null,
      detail: null,
      requestId: null,
      accepted: 0,
      rejected: [],
      warnings: [],
    });
    expect(toTrackingResponse(400, { code: 7, rejected: [null, { pointer: 3 }], warnings: "x" })).toMatchObject({
      code: null,
      rejected: [{ index: 0, eventId: null, code: "unknown", pointer: null, detail: null }],
      warnings: [],
    });
  });

  it("ignores a code on a 202", () => {
    expect(toTrackingResponse(202, { code: "x", accepted: 1 }).code).toBeNull();
  });
});

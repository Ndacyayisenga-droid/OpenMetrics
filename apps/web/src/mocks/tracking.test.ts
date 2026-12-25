import { describe, expect, it } from "vitest";
import { trackingKeys } from "@/mocks/seeds";

const ID = "0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e";
const KEY = trackingKeys[0]!.key;

const post = async (body: string, key: string | null = KEY, viaQuery = false) => {
  const url = `http://api.mock/t/v1/events${key && viaQuery ? `?key=${key}` : ""}`;
  const response = await fetch(url, {
    method: "POST",
    headers: { "Content-Type": "application/json", ...(key && !viaQuery ? { "X-OM-Key": key } : {}) },
    body,
  });
  return { status: response.status, json: await response.json() };
};

describe("mock tracking endpoint", () => {
  it("accepts valid events with the key in the header or the query", async () => {
    const body = JSON.stringify({ events: [{ event_id: ID, name: "signup", properties: { plan: "pro" } }] });
    expect(await post(body)).toEqual({ status: 202, json: { accepted: 1, rejected: [], warnings: [] } });
    expect((await post(body, KEY, true)).status).toBe(202);
  });

  it.each([
    ["no key", "{}", null, 401, "missing_key"],
    ["an unknown key", "{}", "om_pk_unknown", 401, "invalid_key"],
    ["no JSON", "{", KEY, 400, "invalid_json"],
    ["an empty body", "", KEY, 400, "invalid_json"],
    ["no events", "{}", KEY, 400, "invalid_request"],
    ["an empty events array", `{"events":[]}`, KEY, 400, "invalid_request"],
    ["another top-level member", `{"events":[{}],"x":1}`, KEY, 400, "invalid_request"],
    ["101 events", JSON.stringify({ events: Array.from({ length: 101 }, () => ({ event_id: ID, name: "a" })) }), KEY, 413, "batch_too_large"],
  ])("refuses a request with %s", async (_, body, key, status, code) => {
    const response = await post(body, key);
    expect(response.status).toBe(status);
    expect(response.json).toMatchObject({ code, status, request_id: "mock" });
  });

  it.each([
    ["no object", "x", "invalid_event", "/events/0"],
    ["an unknown member", { event_id: ID, name: "a", environment: "x" }, "invalid_event", "/events/0/environment"],
    ["no event_id", { name: "a" }, "invalid_event", "/events/0/event_id"],
    ["a UUIDv4", { event_id: "9b2e4c1a-3f5d-4a6b-8c7d-1e2f3a4b5c6d", name: "a" }, "invalid_event_id", "/events/0/event_id"],
    ["a number as event_id", { event_id: 1, name: "a" }, "invalid_event_id", "/events/0/event_id"],
    ["no name", { event_id: ID }, "invalid_event", "/events/0/name"],
    ["a name with a space", { event_id: ID, name: "sign up" }, "invalid_event_name", "/events/0/name"],
    ["a url that is not http", { event_id: ID, name: "a", url: "ftp://x" }, "invalid_event", "/events/0/url"],
    ["a pageview without url", { event_id: ID, name: "pageview" }, "invalid_event_name", "/events/0/url"],
    ["properties that are not an object", { event_id: ID, name: "a", properties: [1] }, "invalid_event", "/events/0/properties"],
  ])("rejects an event with %s with 422 events_rejected", async (_, event, code, pointer) => {
    const response = await post(JSON.stringify({ events: [event] }));
    expect(response.status).toBe(422);
    expect(response.json).toMatchObject({ code: "events_rejected", accepted: 0, warnings: [], rejected: [{ index: 0, code, pointer }] });
  });

  it("names the event_id of a rejected event only when it is valid", async () => {
    const response = await post(JSON.stringify({ events: [{ event_id: ID, name: "sign up" }, { event_id: "x", name: "a" }] }));
    expect(response.json.rejected).toEqual([
      expect.objectContaining({ index: 0, event_id: ID }),
      expect.not.objectContaining({ event_id: expect.anything() }),
    ]);
  });

  it("accepts the valid events of a mixed request and lists the others", async () => {
    const response = await post(JSON.stringify({ events: [{ event_id: ID, name: "a" }, { event_id: ID, name: "b c" }] }));
    expect(response).toEqual({
      status: 202,
      json: { accepted: 1, warnings: [], rejected: [expect.objectContaining({ index: 1, code: "invalid_event_name" })] },
    });
  });
});

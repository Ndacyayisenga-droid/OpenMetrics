import { spawn } from "node:child_process";
import { createServer, type IncomingMessage, type Server } from "node:http";
import type { AddressInfo } from "node:net";
import { fileURLToPath } from "node:url";
import { afterEach, describe, expect, it, vi } from "vitest";
import {
  MAX_BODY_BYTES,
  OpenMetrics,
  retryAfter,
  uuidv7,
  type DropReason,
  type DroppedEvent,
  type OpenMetricsOptions,
} from "../src/index.js";
import { parse } from "./protocol.js";

const UUID_V7 = /^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;

type Answer = Response | Error | (() => Response | Promise<Response>);

/** A fetch that gives the answers in order (the last one again when they run out) and records each request. */
function fakeFetch(...answers: Answer[]) {
  const requests: { url: string; init: RequestInit; events: ReturnType<typeof parse> }[] = [];
  const fetch = vi.fn(async (url: string | URL | Request, init?: RequestInit) => {
    requests.push({ url: String(url), init: init!, events: parse(init!.body as string) });
    const answer = answers[Math.min(requests.length - 1, answers.length - 1)]!;
    if (answer instanceof Error) throw answer;
    return typeof answer == "function" ? answer() : answer.clone();
  });
  return { fetch: fetch as unknown as typeof globalThis.fetch, requests };
}

const accepted = (count = 1) =>
  new Response(JSON.stringify({ accepted: count, rejected: [], warnings: [] }), { status: 202 });
const problem = (status: number, code: string, extra: object = {}, headers: Record<string, string> = {}) =>
  new Response(JSON.stringify({ type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, ...extra }), {
    status,
    headers: { "content-type": "application/problem+json", ...headers },
  });

const clients: OpenMetrics[] = [];

/** A client with short retry delays, no timer and no beforeExit hook, unless the test asks for them. */
function client(options: Partial<OpenMetricsOptions> = {}) {
  const drops: { reason: DropReason; events: DroppedEvent[] }[] = [];
  const om = new OpenMetrics({
    apiKey: "om_sk_abcdefghijklmnopqrstuvwxyz012345",
    trackingKey: "om_pk_abcdefghijklmnop",
    api: "https://ingest.example.com",
    flushInterval: 0,
    flushOnExit: false,
    minRetryDelay: 1,
    maxRetryDelay: 20,
    onDrop: (events, reason) => drops.push({ reason, events }),
    ...options,
  });
  clients.push(om);
  return { om, drops };
}

afterEach(async () => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  await Promise.all(clients.splice(0).map((om) => om.shutdown(0)));
});

describe("track", () => {
  it("buffers an event with a UUIDv7 event_id, the time of the call and the visitor as context", async () => {
    // GIVEN
    const { fetch, requests } = fakeFetch(accepted(3));
    const { om } = client({ fetch });
    const before = Date.now();
    // WHEN
    const id = om.track("signup", { plan: "pro", cart: { items: { count: 2 } } }, {
      revenue: { amount: "49.99", currency: "EUR" },
      visitor: { ip: "203.0.113.7", userAgent: "Mozilla/5.0" },
      url: "https://shop.example.com/checkout",
      referrer: "https://www.example.org/",
      schemaVersion: 2,
    });
    const page = om.pageview("https://shop.example.com/", { timestamp: new Date("2026-12-26T10:00:00Z") });
    const bare = om.track("ping");
    expect(requests).toHaveLength(0);
    await om.flush();
    // THEN
    expect(id).toMatch(UUID_V7);
    expect(requests).toHaveLength(1);
    const [signup, pageview, ping] = requests[0]!.events;
    expect(signup).toEqual({
      event_id: id,
      name: "signup",
      timestamp: expect.any(String),
      url: "https://shop.example.com/checkout",
      referrer: "https://www.example.org/",
      schema_version: 2,
      revenue: { amount: "49.99", currency: "EUR" },
      properties: { plan: "pro", cart: { items: { count: 2 } } },
      context: { ip: "203.0.113.7", user_agent: "Mozilla/5.0" },
    });
    expect(Date.parse(signup!.timestamp)).toBeGreaterThanOrEqual(before - 1);
    expect(pageview).toMatchObject({ event_id: page, name: "pageview", url: "https://shop.example.com/", timestamp: "2026-12-26T10:00:00.000Z" });
    expect(ping).toEqual({ event_id: bare, name: "ping", timestamp: expect.any(String) });
  });

  it("sends what was passed when it was tracked, not later changes to the objects", async () => {
    // GIVEN
    const { fetch, requests } = fakeFetch(accepted());
    const { om } = client({ fetch });
    const properties: Record<string, string | undefined> = { plan: "pro", note: undefined };
    // WHEN
    om.track("signup", properties);
    properties.plan = "free";
    await om.flush();
    // THEN
    expect(requests[0]!.events[0]!.properties).toEqual({ plan: "pro" });
  });

  it("drops the oldest event when the buffer is full and counts it", async () => {
    // GIVEN
    const { fetch, requests } = fakeFetch(accepted(3));
    const { om, drops } = client({ fetch, maxBufferSize: 3 });
    // WHEN
    const ids = ["a", "b", "c", "d", "e"].map((name) => om.track(name));
    // THEN
    expect(drops.map(({ reason, events }) => [reason, events.map(({ event }) => event.event_id)])).toEqual([
      ["buffer_full", [ids[0]]],
      ["buffer_full", [ids[1]]],
    ]);
    expect(om.metrics()).toMatchObject({ buffered: 3, dropped: { buffer_full: 2 } });
    await om.flush();
    expect(requests[0]!.events.map(({ name }) => name)).toEqual(["c", "d", "e"]);
    expect(om.metrics()).toMatchObject({ buffered: 0, accepted: 3 });
  });
});

describe("sending", () => {
  it("posts to the events endpoint with the secret key as bearer and the tracking key in X-OM-Key", async () => {
    // GIVEN a real HTTP server as ingest
    const seen: { url?: string; method?: string; headers: IncomingMessage["headers"]; body: string }[] = [];
    const server = await listen((request, body) => {
      seen.push({ url: request.url, method: request.method, headers: request.headers, body });
      return { status: 202, body: JSON.stringify({ accepted: 1, rejected: [], warnings: [] }) };
    });
    const { om } = client({ api: `${server.url}/`, fetch: globalThis.fetch });
    // WHEN
    om.track("signup");
    await om.flush();
    server.close();
    // THEN
    expect(seen).toHaveLength(1);
    expect(seen[0]).toMatchObject({ url: "/t/v1/events", method: "POST" });
    expect(seen[0]!.headers).toMatchObject({
      authorization: "Bearer om_sk_abcdefghijklmnopqrstuvwxyz012345",
      "x-om-key": "om_pk_abcdefghijklmnop",
      "content-type": "application/json",
    });
    expect(parse(seen[0]!.body)).toHaveLength(1);
    expect(om.metrics()).toMatchObject({ accepted: 1, retries: 0 });
  });

  it("drops any number of trailing slashes from api, quickly", async () => {
    // GIVEN
    const { fetch, requests } = fakeFetch(accepted());
    const started = Date.now();
    const { om } = client({ fetch, api: "https://ingest.example.com" + "/".repeat(100_000) });
    // WHEN
    om.track("a");
    await om.flush();
    // THEN
    expect(Date.now() - started).toBeLessThan(1000);
    expect(requests[0]!.url).toBe("https://ingest.example.com/t/v1/events");
  });

  it("sends at most batchSize events per request, in the order they were tracked", async () => {
    // GIVEN
    const { fetch, requests } = fakeFetch(accepted(100));
    const { om } = client({ fetch, maxBufferSize: 1000, batchSize: 100 });
    // WHEN
    for (let i = 0; i < 250; i++) om.track(`e${i}`);
    await om.flush();
    // THEN
    expect(requests.map(({ events }) => events.length)).toEqual([100, 100, 50]);
    expect(requests.flatMap(({ events }) => events.map(({ name }) => name))).toEqual(
      Array.from({ length: 250 }, (_, i) => `e${i}`),
    );
  });

  it("starts sending as soon as a batch is full, without a flush", async () => {
    // GIVEN
    const { fetch, requests } = fakeFetch(accepted(2));
    const { om } = client({ fetch, batchSize: 2 });
    // WHEN
    om.track("a");
    om.track("b");
    // THEN
    await vi.waitFor(() => expect(requests).toHaveLength(1));
  });

  it("sends what is buffered every flushInterval", async () => {
    // GIVEN
    const { fetch, requests } = fakeFetch(accepted());
    const { om } = client({ fetch, flushInterval: 20 });
    // WHEN
    om.track("a");
    // THEN
    await vi.waitFor(() => expect(requests).toHaveLength(1));
  });

  it("keeps each body within the server limit by sending fewer events", async () => {
    // GIVEN events of about 50 KB each
    const { fetch, requests } = fakeFetch(accepted());
    const { om } = client({ fetch });
    const properties = Object.fromEntries(Array.from({ length: 50 }, (_, i) => [`p${i}`, "x".repeat(1000)]));
    // WHEN
    for (let i = 0; i < 25; i++) om.track("big", properties);
    await om.flush();
    // THEN
    expect(requests.length).toBeGreaterThan(2);
    for (const { init } of requests) expect(Buffer.byteLength(init.body as string)).toBeLessThanOrEqual(MAX_BODY_BYTES);
    expect(requests.reduce((sum, { events }) => sum + events.length, 0)).toBe(25);
  });

  it("shares one run between flushes made while it sends", async () => {
    // GIVEN
    const { fetch, requests } = fakeFetch(accepted());
    const { om } = client({ fetch });
    om.track("a");
    // WHEN
    const first = om.flush();
    const second = om.flush();
    await Promise.all([first, second]);
    // THEN
    expect(first).toBe(second);
    expect(requests).toHaveLength(1);
  });
});

describe("retries", () => {
  it.each([
    ["a network error", new TypeError("fetch failed")],
    ["503", problem(503, "storage_unavailable")],
    ["500", new Response("", { status: 500 })],
    ["429", problem(429, "rate_limited")],
  ])("sends the same events with the same event_ids again after %s", async (_, failure) => {
    // GIVEN
    const { fetch, requests } = fakeFetch(failure, failure, accepted(2));
    const { om, drops } = client({ fetch });
    om.track("a");
    om.track("b");
    // WHEN
    await om.flush();
    // THEN
    expect(requests).toHaveLength(3);
    expect(new Set(requests.map(({ init }) => init.body)).size).toBe(1);
    expect(requests[2]!.events.map(({ event_id }) => event_id)).toEqual(requests[0]!.events.map(({ event_id }) => event_id));
    expect(drops).toEqual([]);
    expect(om.metrics()).toMatchObject({ accepted: 2, retries: 2 });
  });

  it("waits with exponential backoff and jitter between retries", async () => {
    // GIVEN the largest jitter, so each wait is minRetryDelay × 2^attempt
    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout", "Date"] });
    vi.spyOn(Math, "random").mockReturnValue(0.999999);
    const failure = problem(503, "storage_unavailable");
    const { fetch, requests } = fakeFetch(failure, failure, failure, failure, accepted());
    const { om } = client({ fetch, minRetryDelay: 100, maxRetryDelay: 500 });
    om.track("a");
    // WHEN
    const done = om.flush();
    // THEN 100, 200, 400, then 500 (the maximum) milliseconds pass between the requests
    await vi.advanceTimersByTimeAsync(0);
    expect(requests).toHaveLength(1);
    await vi.advanceTimersByTimeAsync(99);
    expect(requests).toHaveLength(1);
    await vi.advanceTimersByTimeAsync(1);
    expect(requests).toHaveLength(2);
    await vi.advanceTimersByTimeAsync(199);
    expect(requests).toHaveLength(2);
    await vi.advanceTimersByTimeAsync(1);
    expect(requests).toHaveLength(3);
    await vi.advanceTimersByTimeAsync(399);
    expect(requests).toHaveLength(3);
    await vi.advanceTimersByTimeAsync(1);
    expect(requests).toHaveLength(4);
    await vi.advanceTimersByTimeAsync(499);
    expect(requests).toHaveLength(4);
    await vi.advanceTimersByTimeAsync(1);
    await done;
    expect(requests).toHaveLength(5);
  });

  it("waits at least half of the backoff, so jitter never sends a retry at once", async () => {
    // GIVEN no jitter at all
    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout", "Date"] });
    vi.spyOn(Math, "random").mockReturnValue(0);
    const { fetch, requests } = fakeFetch(problem(503, "storage_unavailable"), accepted());
    const { om } = client({ fetch, minRetryDelay: 100, maxRetryDelay: 1000 });
    om.track("a");
    // WHEN
    const done = om.flush();
    await vi.advanceTimersByTimeAsync(49);
    // THEN
    expect(requests).toHaveLength(1);
    await vi.advanceTimersByTimeAsync(1);
    await done;
    expect(requests).toHaveLength(2);
  });

  it("waits as long as Retry-After asks when that is longer than the backoff", async () => {
    // GIVEN
    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout", "Date"] });
    const { fetch, requests } = fakeFetch(problem(429, "rate_limited", {}, { "retry-after": "2" }), accepted());
    const { om } = client({ fetch, minRetryDelay: 1, maxRetryDelay: 5000 });
    om.track("a");
    // WHEN
    const done = om.flush();
    await vi.advanceTimersByTimeAsync(1999);
    // THEN
    expect(requests).toHaveLength(1);
    await vi.advanceTimersByTimeAsync(1);
    await done;
    expect(requests).toHaveLength(2);
  });

  it("gives up at once when Retry-After is longer than maxRetryDelay", async () => {
    // GIVEN the event quota is used up until the next billing period
    const { fetch, requests } = fakeFetch(problem(429, "quota_exceeded", {}, { "retry-after": "86400" }));
    const { om, drops } = client({ fetch, maxRetryDelay: 30_000 });
    const id = om.track("a");
    // WHEN
    await om.flush();
    // THEN
    expect(requests).toHaveLength(1);
    expect(drops).toEqual([{ reason: "delivery_failed", events: [{ event: expect.objectContaining({ event_id: id }), status: 429, code: "quota_exceeded" }] }]);
  });

  it("drops the events as delivery_failed after maxRetries retries", async () => {
    // GIVEN
    const { fetch, requests } = fakeFetch(problem(503, "storage_unavailable"));
    const { om, drops } = client({ fetch, maxRetries: 3 });
    om.track("a");
    // WHEN
    await om.flush();
    // THEN
    expect(requests).toHaveLength(4);
    expect(drops).toEqual([{ reason: "delivery_failed", events: [expect.objectContaining({ status: 503, code: "storage_unavailable" })] }]);
    expect(om.metrics()).toMatchObject({ retries: 3, accepted: 0, dropped: { delivery_failed: 1 } });
  });

  it("reports a network error that never ends without a status", async () => {
    // GIVEN
    const { fetch } = fakeFetch(new TypeError("fetch failed"));
    const { om, drops } = client({ fetch, maxRetries: 1 });
    om.track("a");
    // WHEN
    await om.flush();
    // THEN
    expect(drops[0]!.events[0]).toEqual({ event: expect.objectContaining({ name: "a" }) });
  });

  it.each([
    [400, "invalid_request"],
    [401, "invalid_key"],
    [403, "insufficient_scope"],
    [413, "payload_too_large"],
    [422, "validation_failed"],
  ])("never sends a request again after %i", async (status, code) => {
    // GIVEN
    const { fetch, requests } = fakeFetch(problem(status, code));
    const { om, drops } = client({ fetch });
    om.track("a");
    // WHEN
    await om.flush();
    // THEN
    expect(requests).toHaveLength(1);
    expect(drops).toEqual([{ reason: "rejected", events: [expect.objectContaining({ status, code })] }]);
    expect(om.metrics()).toMatchObject({ retries: 0, dropped: { rejected: 1 } });
  });

  it("splits a batch that is too large into two requests instead", async () => {
    // GIVEN
    const { fetch, requests } = fakeFetch(problem(413, "payload_too_large"), accepted(2), accepted(1));
    const { om, drops } = client({ fetch });
    for (const name of ["a", "b", "c"]) om.track(name);
    // WHEN
    await om.flush();
    // THEN
    expect(requests.map(({ events }) => events.map(({ name }) => name))).toEqual([["a", "b", "c"], ["a", "b"], ["c"]]);
    expect(drops).toEqual([]);
    expect(om.metrics()).toMatchObject({ accepted: 3, retries: 0 });
  });

  it("drops only the events ingest rejected one by one, and counts the accepted ones and warnings", async () => {
    // GIVEN a partly accepted batch, then one with no event accepted
    const partly = new Response(
      JSON.stringify({ accepted: 2, rejected: [{ index: 1, code: "nesting_too_deep" }], warnings: [{ index: 2, code: "value_truncated" }] }),
      { status: 202 },
    );
    const none = problem(422, "events_rejected", { accepted: 0, rejected: [{ index: 0, code: "invalid_event_name" }], warnings: [] });
    const { fetch, requests } = fakeFetch(partly, none);
    const { om, drops } = client({ fetch, batchSize: 3 });
    const ids = ["a", "b", "c"].map((name) => om.track(name));
    await vi.waitFor(() => expect(requests).toHaveLength(1));
    const bad = om.track("d");
    // WHEN
    await om.flush();
    // THEN
    expect(requests).toHaveLength(2);
    expect(drops).toEqual([
      { reason: "rejected", events: [{ event: expect.objectContaining({ event_id: ids[1] }), status: 202, code: "nesting_too_deep" }] },
      { reason: "rejected", events: [{ event: expect.objectContaining({ event_id: bad }), status: 422, code: "invalid_event_name" }] },
    ]);
    expect(om.metrics()).toMatchObject({ accepted: 2, warned: 1, dropped: { rejected: 2 } });
  });

  it("keeps delivering when onDrop throws", async () => {
    // GIVEN
    const { fetch, requests } = fakeFetch(problem(400, "invalid_request"), accepted());
    const { om } = client({
      fetch,
      batchSize: 1,
      onDrop: () => {
        throw new Error("broken callback");
      },
    });
    // WHEN
    om.track("a");
    om.track("b");
    await om.flush();
    // THEN
    expect(requests).toHaveLength(2);
    expect(om.metrics()).toMatchObject({ accepted: 1, dropped: { rejected: 1 } });
  });
});

describe("duplicates", () => {
  it("sends events again with the same event_ids when ingest stored them but the answer was lost, so ingest stores them once", async () => {
    // GIVEN an ingest that drops repeated event_ids as ingest does (section 7.4), and loses its first answer
    const stored = new Map<string, number>();
    let requests = 0;
    const server = await listen((_, body) => {
      requests++;
      for (const { event_id } of parse(body)) stored.set(event_id, (stored.get(event_id) ?? 0) + 1);
      return requests == 1 ? "hang-up" : { status: 202, body: JSON.stringify({ accepted: 2, rejected: [], warnings: [] }) };
    });
    const { om, drops } = client({ api: server.url, fetch: globalThis.fetch });
    const ids = [om.track("a"), om.track("b")];
    // WHEN
    await om.flush();
    server.close();
    // THEN
    expect(requests).toBe(2);
    expect([...stored.keys()].sort()).toEqual([...ids].sort());
    expect([...stored.values()]).toEqual([2, 2]);
    expect(drops).toEqual([]);
    expect(om.metrics()).toMatchObject({ accepted: 2, retries: 1 });
  });

  it("sends events again with the same event_ids after a request timed out", async () => {
    // GIVEN an ingest that answers the first request too late
    const bodies: string[] = [];
    const server = await listen(async (_, body) => {
      bodies.push(body);
      if (bodies.length == 1) await new Promise((resolve) => setTimeout(resolve, 300));
      return { status: 202, body: JSON.stringify({ accepted: 1, rejected: [], warnings: [] }) };
    });
    const { om } = client({ api: server.url, fetch: globalThis.fetch, timeout: 50 });
    om.track("a");
    // WHEN
    await om.flush();
    server.close();
    // THEN
    expect(bodies.length).toBeGreaterThanOrEqual(2);
    expect(new Set(bodies).size).toBe(1);
    expect(om.metrics()).toMatchObject({ accepted: 1 });
  });

  it("gives every event its own event_id", () => {
    const ids = new Set(Array.from({ length: 10_000 }, () => uuidv7()));
    expect(ids.size).toBe(10_000);
    for (const id of [...ids].slice(0, 100)) expect(id).toMatch(UUID_V7);
  });
});

describe("shutdown", () => {
  it("sends what is buffered, then drops events tracked afterwards as closed", async () => {
    // GIVEN
    const { fetch, requests } = fakeFetch(accepted());
    const { om, drops } = client({ fetch, flushInterval: 60_000 });
    om.track("a");
    // WHEN
    await om.shutdown();
    const late = om.track("b");
    // THEN
    expect(requests.map(({ events }) => events.map(({ name }) => name))).toEqual([["a"]]);
    expect(drops).toEqual([{ reason: "closed", events: [{ event: expect.objectContaining({ event_id: late }) }] }]);
    expect(om.shutdown()).toBe(om.shutdown());
  });

  it("stops waiting for a retry when the timeout passes and drops the events as shutdown", async () => {
    // GIVEN ingest asks to wait 20 seconds
    const { fetch, requests } = fakeFetch(problem(503, "service_unavailable", {}, { "retry-after": "20" }));
    const { om, drops } = client({ fetch, maxRetryDelay: 60_000 });
    om.track("a");
    void om.flush();
    await vi.waitFor(() => expect(requests).toHaveLength(1));
    // the client has read the answer and is waiting for the retry
    await new Promise((resolve) => setTimeout(resolve, 50));
    // WHEN
    const started = Date.now();
    await om.shutdown(100);
    // THEN
    expect(Date.now() - started).toBeLessThan(2000);
    expect(requests).toHaveLength(1);
    expect(drops).toEqual([{ reason: "shutdown", events: [expect.objectContaining({ status: 503, code: "service_unavailable" })] }]);
  });

  it("finishes a retry that fits in the timeout", async () => {
    // GIVEN
    const { fetch, requests } = fakeFetch(problem(503, "storage_unavailable"), accepted());
    const { om, drops } = client({ fetch, minRetryDelay: 50, maxRetryDelay: 50 });
    om.track("a");
    void om.flush();
    await vi.waitFor(() => expect(requests).toHaveLength(1));
    // WHEN
    await om.shutdown(5000);
    // THEN
    expect(requests).toHaveLength(2);
    expect(drops).toEqual([]);
  });

  it("adds a beforeExit hook only when asked and removes it on shutdown", async () => {
    const before = process.listenerCount("beforeExit");
    const { om } = client({ flushOnExit: true, fetch: fakeFetch(accepted()).fetch });
    expect(process.listenerCount("beforeExit")).toBe(before + 1);
    await om.shutdown();
    expect(process.listenerCount("beforeExit")).toBe(before);
    client({ fetch: fakeFetch(accepted()).fetch });
    expect(process.listenerCount("beforeExit")).toBe(before);
  });

  it("sends what is buffered when a script ends without calling flush", async () => {
    // GIVEN a script that tracks one event and ends, with the default timer and beforeExit hook
    const bodies: string[] = [];
    const server = await listen((_, body) => {
      bodies.push(body);
      return { status: 202, body: JSON.stringify({ accepted: 1, rejected: [], warnings: [] }) };
    });
    const source = fileURLToPath(new URL("../src/index.ts", import.meta.url));
    const script = `
      const { OpenMetrics } = await import(${JSON.stringify(source)});
      const om = new OpenMetrics({ apiKey: "om_sk_abcdefghijklmnopqrstuvwxyz012345", trackingKey: "om_pk_abcdefghijklmnop", api: ${JSON.stringify(server.url)} });
      om.track("job.done", { items: 3 });`;
    // WHEN
    const code = await new Promise<number | null>((resolve) => {
      const child = spawn(process.execPath, ["--input-type=module", "-e", script], { stdio: "inherit" });
      child.on("exit", resolve);
    });
    server.close();
    // THEN
    expect(code).toBe(0);
    expect(bodies.map((body) => parse(body).map(({ name }) => name))).toEqual([["job.done"]]);
  });
});

describe("settings", () => {
  it.each([
    [{ apiKey: "" }, "apiKey is required"],
    [{ trackingKey: " " }, "trackingKey is required"],
    [{ api: "ingest.example.com" }, "api must be an absolute http or https URL"],
    [{ api: "ftp://ingest.example.com" }, "api must be an absolute http or https URL"],
    [{ batchSize: 101 }, "batchSize must be a whole number from 1 to 100"],
    [{ batchSize: 0 }, "batchSize must be a whole number from 1 to 100"],
    [{ maxBufferSize: 1.5 }, "maxBufferSize must be a whole number from 1"],
    [{ maxRetryDelay: 1, minRetryDelay: 10 }, "maxRetryDelay must be a whole number from 10"],
  ])("refuses %j", (options, message) => {
    expect(() => client(options as Partial<OpenMetricsOptions>)).toThrow(message);
  });
});

describe("retryAfter", () => {
  it("reads delay-seconds and HTTP dates", () => {
    const now = Date.parse("2026-12-26T10:00:00Z");
    expect(retryAfter("120", now)).toBe(120_000);
    expect(retryAfter(" 0 ", now)).toBe(0);
    expect(retryAfter("Sat, 26 Dec 2026 10:00:30 GMT", now)).toBe(30_000);
    expect(retryAfter("Sat, 26 Dec 2026 09:00:00 GMT", now)).toBe(0);
    expect(retryAfter("soon", now)).toBeUndefined();
    expect(retryAfter("-5", now)).toBeUndefined();
    expect(retryAfter(null, now)).toBeUndefined();
  });
});

type Handler = (
  request: IncomingMessage,
  body: string,
) => { status: number; body: string } | "hang-up" | Promise<{ status: number; body: string } | "hang-up">;

/** A local HTTP server; "hang-up" closes the connection without an answer, after the handler has seen the request. */
async function listen(handler: Handler): Promise<{ url: string; close: () => void }> {
  const server: Server = createServer((request, response) => {
    let body = "";
    request.setEncoding("utf8");
    request.on("data", (chunk: string) => (body += chunk));
    request.on("end", () => {
      void Promise.resolve(handler(request, body)).then((answer) => {
        if (answer == "hang-up") {
          request.socket.destroy();
          return;
        }
        response.writeHead(answer.status, { "content-type": "application/json" }).end(answer.body);
      });
    });
  });
  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  const { port } = server.address() as AddressInfo;
  return {
    url: `http://127.0.0.1:${port}`,
    close: () => {
      server.closeAllConnections();
      server.close();
    },
  };
}

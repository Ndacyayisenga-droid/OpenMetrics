import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { consoleDebug, type Debug } from "../src/debug";
import { createTracker, IGNORE, MAX_RETRIES, type TrackedEvent } from "../src/tracker";
import { browser, parse } from "./helpers";

// The debug build (T9): the tracker reports to a Debug only when DEBUG is true, and consoleDebug prints ingest's
// answers with their reason codes.

const KEY = "om_pk_test_1234";
const global = globalThis as { DEBUG?: boolean };

const event: TrackedEvent = { event_id: "0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e", name: "signup", url: "https://shop.example.com/" };

const json = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });

function recorder() {
  const log = { log: vi.fn(), warn: vi.fn(), error: vi.fn() };
  const lines = () =>
    [...log.log.mock.calls.map((c) => ["log", c[0]]), ...log.warn.mock.calls.map((c) => ["warn", c[0]]), ...log.error.mock.calls.map((c) => ["error", c[0]])];
  return { log, lines };
}

/** Lets the answer's body be read. */
const settle = () => new Promise((resolve) => setTimeout(resolve, 0));

describe("consoleDebug", () => {
  it("prints an accepted event", async () => {
    const { log, lines } = recorder();
    consoleDebug(log).answered(event, json(202, { accepted: 1, rejected: [], warnings: [] }));
    await settle();
    expect(lines()).toEqual([["log", 'Open Metrics: "signup" accepted (202)']]);
  });

  it("prints every warning of an accepted event with its reason code, pointer and detail", async () => {
    const { log, lines } = recorder();
    consoleDebug(log).answered(
      event,
      json(202, {
        accepted: 1,
        rejected: [],
        warnings: [
          { index: 0, code: "personal_data_suspected", pointer: "/events/0/properties/email", detail: "The value of email looks like an email address." },
          { index: 0, code: "unknown_property" },
        ],
      }),
    );
    await settle();
    expect(lines()).toEqual([
      ["warn", 'Open Metrics: "signup" accepted with a warning: personal_data_suspected at /events/0/properties/email: The value of email looks like an email address.'],
      ["warn", 'Open Metrics: "signup" accepted with a warning: unknown_property'],
    ]);
  });

  it("prints a rejected event with the reason code of ingest's answer", async () => {
    const { log, lines } = recorder();
    consoleDebug(log).answered(
      event,
      json(422, {
        code: "events_rejected",
        accepted: 0,
        rejected: [{ index: 0, code: "schema_violation", pointer: "/events/0/properties/plan", detail: "plan must be one of free, pro." }],
        warnings: [],
      }),
    );
    await settle();
    expect(lines()).toEqual([
      ["error", 'Open Metrics: "signup" rejected (422): schema_violation at /events/0/properties/plan: plan must be one of free, pro.'],
    ]);
  });

  it("prints a refused request with its reason code and detail", async () => {
    const { log, lines } = recorder();
    consoleDebug(log).answered(event, json(403, { code: "origin_not_allowed", detail: "Add the hostname in the site settings." }));
    await settle();
    expect(lines()).toEqual([
      ["error", 'Open Metrics: "signup" not accepted (403): origin_not_allowed: Add the hostname in the site settings.'],
    ]);
  });

  it.each([
    ["no body", new Response(null, { status: 502 })],
    ["a body that is not JSON", new Response("Bad gateway", { status: 502 })],
    ["JSON that is no object", json(502, null)],
  ])("names a refusal with %s by its status", async (_, response) => {
    const { log, lines } = recorder();
    consoleDebug(log).answered(event, response);
    await settle();
    expect(lines()).toEqual([["error", 'Open Metrics: "signup" not accepted (502): no reason code']]);
  });

  it("prints sends with fetch, retries and beacons", () => {
    const { log } = recorder();
    const debug = consoleDebug(log);
    debug.sending([event], 0);
    debug.sending([event], 2);
    debug.sending([event, { ...event, name: "pageview" }], null);
    debug.retrying(event, 2000);
    expect(log.log.mock.calls).toEqual([
      ['Open Metrics: sending "signup"', [event]],
      ['Open Metrics: sending "signup" (retry 2)', [event]],
      ['Open Metrics: sending "signup", "pageview" with sendBeacon; its answer cannot be read', [event, { ...event, name: "pageview" }]],
      ['Open Metrics: sending "signup" again in 2 s'],
    ]);
  });

  it("warns about an event that got no answer", () => {
    const { log } = recorder();
    const error = new TypeError("Failed to fetch");
    consoleDebug(log).failed(event, error);
    expect(log.warn).toHaveBeenCalledWith('Open Metrics: "signup" got no answer: a network error, an ad blocker or a cancelled request', error);
  });

  it("prints to the console by default", async () => {
    const spy = vi.spyOn(console, "log").mockImplementation(() => {});
    consoleDebug().retrying(event, 1000);
    expect(spy).toHaveBeenCalledWith('Open Metrics: sending "signup" again in 1 s');
    spy.mockRestore();
  });
});

describe("the tracker's debug hooks", () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => {
    vi.useRealTimers();
    global.DEBUG = false;
  });

  function spy(): Debug & { calls: string[] } {
    const calls: string[] = [];
    return {
      calls,
      sending: (events, attempt) => void calls.push(`sending ${events.map((e) => e.name).join(",")} ${attempt}`),
      answered: (e, response) => void calls.push(`answered ${e.name} ${response.status}`),
      failed: (e, error) => void calls.push(`failed ${e.name} ${(error as Error).message}`),
      retrying: (e, ms) => void calls.push(`retrying ${e.name} ${ms}`),
      ignored: (e, signal) => void calls.push(`ignored ${e.name}${signal ? " signal" : ""}`),
    };
  }

  it("reports each send, answer and retry in the debug build", async () => {
    // GIVEN
    global.DEBUG = true;
    const b = browser();
    b.fetch
      .mockResolvedValueOnce(new Response(null, { status: 503 }))
      .mockRejectedValueOnce(new TypeError("Failed to fetch"))
      .mockResolvedValueOnce(new Response(null, { status: 202 }));
    const debug = spy();

    // WHEN
    createTracker({ key: KEY, api: "https://ingest.example.com", win: b.win }, debug).pageview();
    await vi.runAllTimersAsync();

    // THEN
    expect(debug.calls).toEqual([
      "sending pageview 0",
      "answered pageview 503",
      "retrying pageview 1000",
      "sending pageview 1",
      "failed pageview Failed to fetch",
      "retrying pageview 2000",
      "sending pageview 2",
      "answered pageview 202",
    ]);
  });

  it("stops reporting retries after the last one", async () => {
    global.DEBUG = true;
    const b = browser();
    b.fetch.mockResolvedValue(new Response(null, { status: 429 }));
    const debug = spy();
    createTracker({ key: KEY, api: "https://ingest.example.com", win: b.win }, debug).pageview();
    await vi.runAllTimersAsync();
    expect(debug.calls.filter((call) => call.startsWith("retrying"))).toHaveLength(MAX_RETRIES);
    expect(debug.calls.filter((call) => call.startsWith("answered"))).toHaveLength(1 + MAX_RETRIES);
  });

  it("reports beacons, which have no answer", async () => {
    global.DEBUG = true;
    const b = browser();
    b.fetch.mockResolvedValue(new Response(null, { status: 503 }));
    const debug = spy();
    createTracker({ key: KEY, api: "https://ingest.example.com", win: b.win }, debug).pageview();
    await vi.advanceTimersByTimeAsync(0);

    b.hide("pagehide");

    expect(debug.calls).toEqual(["sending pageview 0", "answered pageview 503", "retrying pageview 1000", "sending pageview null"]);
    expect(parse(b.sendBeacon.mock.calls[0]![1])).toHaveLength(1);
  });

  it("reports nothing in the regular build, even when given a Debug", async () => {
    const b = browser();
    b.fetch.mockRejectedValueOnce(new TypeError("Failed to fetch"));
    const debug = spy();
    createTracker({ key: KEY, api: "https://ingest.example.com", win: b.win }, debug).pageview();
    await vi.runAllTimersAsync();
    b.hide("pagehide");
    expect(b.fetch).toHaveBeenCalledTimes(2);
    expect(debug.calls).toEqual([]);
  });

  it("works without a Debug in the debug build", async () => {
    global.DEBUG = true;
    const b = browser();
    b.fetch.mockRejectedValueOnce(new TypeError("Failed to fetch"));
    createTracker({ key: KEY, api: "https://ingest.example.com", win: b.win }).pageview();
    await vi.runAllTimersAsync();
    expect(b.fetch).toHaveBeenCalledTimes(2);
  });

  it("reports events a browser with the opt-out flag does not send", async () => {
    // GIVEN
    global.DEBUG = true;
    const b = browser();
    b.win.localStorage.setItem(IGNORE, "1");
    const debug = spy();

    // WHEN
    createTracker({ key: "om_pk_test", api: "https://ingest.example.com", win: b.win }, debug).pageview();
    await vi.runAllTimersAsync();

    // THEN
    expect(debug.calls).toEqual(["ignored pageview"]);
    expect(b.fetch).not.toHaveBeenCalled();
  });

  it("reports events a browser with Do-Not-Track does not send, with the reason", async () => {
    // GIVEN
    global.DEBUG = true;
    const b = browser();
    Object.defineProperty(b.win.navigator, "doNotTrack", { value: "1", configurable: true });
    const debug = spy();

    // WHEN
    createTracker({ key: "om_pk_test", api: "https://ingest.example.com", win: b.win, dnt: true }, debug).pageview();
    await vi.runAllTimersAsync();

    // THEN
    expect(debug.calls).toEqual(["ignored pageview signal"]);
  });

  it("explains on the console why nothing is sent", () => {
    // GIVEN
    const log = { log: vi.fn(), warn: vi.fn(), error: vi.fn() };
    const event = { event_id: "x", name: "pageview", url: "https://shop.example.com/" };

    // WHEN
    consoleDebug(log).ignored(event, false);
    consoleDebug(log).ignored(event, true);

    // THEN
    expect(log.log.mock.calls).toEqual([
      ['Open Metrics: "pageview" not sent: this browser is excluded (localStorage openmetrics_ignore)'],
      ['Open Metrics: "pageview" not sent: this browser sends Do-Not-Track or Global Privacy Control, which the site honours (data-dnt)'],
    ]);
  });
});

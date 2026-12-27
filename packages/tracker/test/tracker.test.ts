import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { createTracker, IGNORE, MAX_BATCH, MAX_BODY_BYTES, MAX_RETRIES } from "../src/tracker";
import { browser } from "./helpers";

const KEY = "om_pk_test_1234";
const ENDPOINT = `https://ingest.example.com/t/v1/events?key=${KEY}`;

function start(url?: string, referrer?: string) {
  const b = browser(url, referrer);
  createTracker({ key: KEY, api: "https://ingest.example.com/", win: b.win }).pageview();
  return b;
}

beforeEach(() => vi.useFakeTimers());
afterEach(() => vi.useRealTimers());

describe("pageview on load", () => {
  it("sends one pageview with the URL and the document's referrer", async () => {
    const b = start("https://shop.example.com/pricing?utm_source=news#plans", "https://www.example.org/post");
    await vi.runAllTimersAsync();

    expect(b.fetch).toHaveBeenCalledTimes(1);
    const [url, init] = b.fetch.mock.calls[0]!;
    expect(url).toBe(ENDPOINT);
    expect(init).toMatchObject({ method: "POST", keepalive: true, credentials: "omit" });
    // A string body is sent as text/plain, so the browser needs no CORS preflight.
    expect(typeof init.body).toBe("string");
    expect(init.headers).toBeUndefined();
    expect(b.fetched()).toEqual([
      {
        event_id: expect.stringMatching(/^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/),
        name: "pageview",
        url: "https://shop.example.com/pricing?utm_source=news#plans",
        referrer: "https://www.example.org/post",
      },
    ]);
  });

  it("trims trailing slashes from the API base URL", async () => {
    const b = browser();
    createTracker({ key: KEY, api: "https://ingest.example.com" + "/".repeat(50_000), win: b.win }).pageview();
    await vi.runAllTimersAsync();
    expect(b.fetch.mock.calls[0]![0]).toBe(ENDPOINT);
  });

  it("leaves out the referrer when there is none", async () => {
    const b = start();
    await vi.runAllTimersAsync();
    expect(b.fetched()[0]).not.toHaveProperty("referrer");
  });

  it("stores nothing on the device", async () => {
    const b = start();
    await vi.runAllTimersAsync();
    expect(b.win.document.cookie).toBe("");
    expect(b.win.localStorage.length).toBe(0);
    expect(b.win.sessionStorage.length).toBe(0);
  });
});

describe("single-page-app navigation", () => {
  it("sends a pageview for pushState with the previous page as referrer", async () => {
    const b = start("https://shop.example.com/", "https://www.example.org/");
    b.win.history.pushState({}, "", "/pricing");
    b.win.history.pushState({}, "", "/pricing?plan=pro");
    await vi.runAllTimersAsync();

    expect(b.fetched().map((e) => [e.url, e.referrer])).toEqual([
      ["https://shop.example.com/", "https://www.example.org/"],
      ["https://shop.example.com/pricing", "https://shop.example.com/"],
      ["https://shop.example.com/pricing?plan=pro", "https://shop.example.com/pricing"],
    ]);
    expect(new Set(b.fetched().map((e) => e.event_id)).size).toBe(3);
  });

  it("sends a pageview when going back with popstate", async () => {
    const b = start("https://shop.example.com/");
    b.win.history.pushState({}, "", "/docs");
    // jsdom's back() is asynchronous; replay what the browser does: change the URL, then popstate.
    // The tracker wraps the instance's methods; the prototype's are the browser's own.
    Object.getPrototypeOf(b.win.history).replaceState.call(b.win.history, {}, "", "/");
    b.win.dispatchEvent(new b.win.PopStateEvent("popstate"));
    await vi.runAllTimersAsync();

    expect(b.fetched().map((e) => e.url)).toEqual([
      "https://shop.example.com/",
      "https://shop.example.com/docs",
      "https://shop.example.com/",
    ]);
  });

  it("ignores navigation that keeps the path and query, such as hash changes", async () => {
    const b = start("https://shop.example.com/docs");
    b.win.history.pushState({}, "", "/docs#install");
    b.win.history.pushState({}, "", "/docs#install");
    b.win.dispatchEvent(new b.win.PopStateEvent("popstate"));
    await vi.runAllTimersAsync();
    expect(b.fetched()).toHaveLength(1);
  });

  it("counts replaceState only when the path changes", async () => {
    const b = start("https://shop.example.com/events");
    b.win.history.replaceState({}, "", "/events?range=7d");
    b.win.history.replaceState({}, "", "/login");
    await vi.runAllTimersAsync();

    expect(b.fetched().map((e) => [e.url, e.referrer])).toEqual([
      ["https://shop.example.com/events", undefined],
      ["https://shop.example.com/login", "https://shop.example.com/events?range=7d"],
    ]);
  });

  it("compares the next navigation with the URL a skipped replaceState set", async () => {
    const b = start("https://shop.example.com/events?range=30d");
    b.win.history.replaceState({}, "", "/events?range=7d");
    b.win.history.pushState({}, "", "/events?range=30d");
    await vi.runAllTimersAsync();
    expect(b.fetched().map((e) => e.url)).toEqual([
      "https://shop.example.com/events?range=30d",
      "https://shop.example.com/events?range=30d",
    ]);
  });

  it("keeps the original history methods working", () => {
    const b = start("https://shop.example.com/");
    b.win.history.pushState({ step: 2 }, "", "/two");
    expect(b.win.location.pathname).toBe("/two");
    expect(b.win.history.state).toEqual({ step: 2 });
  });
});

describe("delivery and retries", () => {
  it.each([429, 503])("retries a %i up to %i times with backoff and the same event_id", async (status) => {
    const b = browser();
    b.fetch.mockResolvedValue(new Response(null, { status }));
    createTracker({ key: KEY, api: "https://ingest.example.com", win: b.win }).pageview();

    await vi.advanceTimersByTimeAsync(0);
    expect(b.fetch).toHaveBeenCalledTimes(1);
    await vi.advanceTimersByTimeAsync(999);
    expect(b.fetch).toHaveBeenCalledTimes(1);
    await vi.advanceTimersByTimeAsync(1);
    expect(b.fetch).toHaveBeenCalledTimes(2);
    await vi.advanceTimersByTimeAsync(2000);
    expect(b.fetch).toHaveBeenCalledTimes(3);
    await vi.advanceTimersByTimeAsync(4000);
    expect(b.fetch).toHaveBeenCalledTimes(1 + MAX_RETRIES);
    await vi.runAllTimersAsync();
    expect(b.fetch).toHaveBeenCalledTimes(1 + MAX_RETRIES);

    const ids = new Set(b.fetched().map((e) => e.event_id));
    expect(ids.size).toBe(1);
  });

  it("retries after a network error and stops once accepted", async () => {
    const b = browser();
    b.fetch
      .mockRejectedValueOnce(new TypeError("Failed to fetch"))
      .mockResolvedValueOnce(new Response(null, { status: 202 }));
    createTracker({ key: KEY, api: "https://ingest.example.com", win: b.win }).pageview();
    await vi.runAllTimersAsync();

    expect(b.fetch).toHaveBeenCalledTimes(2);
    expect(b.fetched()[0]!.event_id).toBe(b.fetched()[1]!.event_id);
  });

  it.each([400, 401, 403, 413, 422, 500])("does not retry a %i", async (status) => {
    const b = browser();
    b.fetch.mockResolvedValue(new Response(null, { status }));
    createTracker({ key: KEY, api: "https://ingest.example.com", win: b.win }).pageview();
    await vi.runAllTimersAsync();
    expect(b.fetch).toHaveBeenCalledTimes(1);
  });
});

describe("page hidden or closed", () => {
  it.each(["pagehide", "visibilitychange"] as const)(
    "sends events waiting for a retry with sendBeacon on %s",
    async (event) => {
      const b = browser();
      b.fetch.mockResolvedValue(new Response(null, { status: 503 }));
      createTracker({ key: KEY, api: "https://ingest.example.com", win: b.win }).pageview();
      await vi.advanceTimersByTimeAsync(0);

      b.hide(event);
      expect(b.sendBeacon).toHaveBeenCalledTimes(1);
      expect(b.sendBeacon.mock.calls[0]![0]).toBe(ENDPOINT);
      expect(b.beaconed()[0]!.event_id).toBe(b.fetched()[0]!.event_id);

      // The beacon replaces the retry: its outcome is unknown and it is not repeated.
      await vi.runAllTimersAsync();
      expect(b.fetch).toHaveBeenCalledTimes(1);
      expect(b.sendBeacon).toHaveBeenCalledTimes(1);
    },
  );

  it("splits waiting events into beacons that ingest accepts", async () => {
    // GIVEN: 250 events wait for a retry, some of them large
    const b = browser();
    b.fetch.mockResolvedValue(new Response(null, { status: 503 }));
    const t = createTracker({ key: KEY, api: "https://ingest.example.com", win: b.win });
    for (let i = 0; i < 250; i++) t.track("signup", { note: i % 4 == 0 ? "x".repeat(1000) : "short" });
    await vi.advanceTimersByTimeAsync(0);

    // WHEN
    b.hide("pagehide");

    // THEN: every event once, in requests of at most 100 events and 32 KB
    const bodies = b.sendBeacon.mock.calls.map(([, data]) => data);
    // The first request is full by size before it has 100 events.
    expect(JSON.parse(bodies[0]!).events.length).toBeLessThan(MAX_BATCH);
    for (const data of bodies) {
      expect(JSON.parse(data).events.length).toBeLessThanOrEqual(MAX_BATCH);
      expect(new Blob([data]).size).toBeLessThanOrEqual(MAX_BODY_BYTES);
    }
    expect(new Set(b.beaconed().map((e) => e.event_id)).size).toBe(250);
    expect(b.beaconed()).toHaveLength(250);
  });

  it("sends nothing on pagehide when no event is waiting", async () => {
    const b = start();
    await vi.runAllTimersAsync();
    b.hide("pagehide");
    expect(b.sendBeacon).not.toHaveBeenCalled();
  });

  it("uses sendBeacon for a pageview while the page is hidden", async () => {
    const b = browser();
    const tracker = createTracker({ key: KEY, api: "https://ingest.example.com", win: b.win });
    b.hide("visibilitychange");
    tracker.pageview();
    await vi.runAllTimersAsync();

    expect(b.fetch).not.toHaveBeenCalled();
    expect(b.beaconed()).toHaveLength(1);
  });
});

describe("custom events", () => {
  function tracker() {
    const b = browser("https://shop.example.com/checkout/done");
    const t = createTracker({ key: KEY, api: "https://ingest.example.com", win: b.win });
    return { ...b, t };
  }

  it("sends the name, the page URL, typed properties and revenue", async () => {
    const b = tracker();
    const sent = b.t.track(
      "purchase",
      {
        plan: "premium",
        is_trial: false,
        items: 3,
        discount: null,
        cart: { coupon: "WINTER", value: 59.99, shipping: { method: "express" } },
        tags: ["gift", "express"],
        sizes: [38, 42],
      },
      { revenue: { amount: "49.99", currency: "EUR" } },
    );
    await vi.runAllTimersAsync();

    expect(sent).toBe(true);
    expect(b.fetch.mock.calls[0]![0]).toBe(ENDPOINT);
    expect(b.fetched()).toEqual([
      {
        event_id: expect.stringMatching(/^[0-9a-f-]{36}$/),
        name: "purchase",
        url: "https://shop.example.com/checkout/done",
        properties: {
          plan: "premium",
          is_trial: false,
          items: 3,
          discount: null,
          cart: { coupon: "WINTER", value: 59.99, shipping: { method: "express" } },
          tags: ["gift", "express"],
          sizes: [38, 42],
        },
        revenue: { amount: "49.99", currency: "EUR" },
      },
    ]);
  });

  it("sends a name alone, a number amount and a refund", async () => {
    const b = tracker();
    b.t.track("signup");
    b.t.track("checkout.completed", undefined, { revenue: { amount: 19.5, currency: "USD" } });
    b.t.track("order:refund", {}, { revenue: { amount: "-19.5", currency: "USD" } });
    await vi.runAllTimersAsync();

    expect(b.fetched().map(({ name, properties, revenue }) => ({ name, properties, revenue }))).toEqual([
      { name: "signup", properties: undefined, revenue: undefined },
      { name: "checkout.completed", properties: undefined, revenue: { amount: 19.5, currency: "USD" } },
      { name: "order:refund", properties: {}, revenue: { amount: "-19.5", currency: "USD" } },
    ]);
  });

  it("leaves out properties whose value is undefined", async () => {
    const b = tracker();
    b.t.track("signup", { plan: "pro", coupon: undefined });
    await vi.runAllTimersAsync();
    expect(b.fetched()[0]!.properties).toEqual({ plan: "pro" });
  });

  it("sends only the revenue's amount and currency", async () => {
    const b = tracker();
    const revenue = { amount: "1", currency: "EUR", note: "x" };
    b.t.track("purchase", undefined, { revenue });
    await vi.runAllTimersAsync();
    expect(b.fetched()[0]!.revenue).toEqual({ amount: "1", currency: "EUR" });
  });

  it.each<[string, unknown[]]>([
    ["an empty name", [""]],
    ["the reserved name pageview", ["pageview", {}]],
    ["a name with a space", ["sign up"]],
    ["a name of 121 characters", ["a".repeat(121)]],
    ["a name that is not a string", [42]],
    ["properties that are an array", ["signup", ["pro"]]],
    ["properties that are a string", ["signup", "pro"]],
    ["a lower-case currency", ["purchase", {}, { revenue: { amount: "1", currency: "eur" } }]],
    ["a revenue without currency", ["purchase", {}, { revenue: { amount: "1" } }]],
    ["a revenue without amount", ["purchase", {}, { revenue: { currency: "EUR" } }]],
    ["an amount that is not a number", ["purchase", {}, { revenue: { amount: Number.NaN, currency: "EUR" } }]],
    ["an amount of null", ["purchase", {}, { revenue: { amount: null, currency: "EUR" } }]],
  ])("sends nothing and warns for %s", async (_, args) => {
    const warn = vi.spyOn(console, "warn").mockImplementation(() => {});
    const b = tracker();
    const sent = (b.t.track as (...a: unknown[]) => boolean)(...args);
    await vi.runAllTimersAsync();

    expect(sent).toBe(false);
    expect(b.fetch).not.toHaveBeenCalled();
    expect(warn).toHaveBeenCalledWith(expect.stringContaining("Open Metrics: event"));
    warn.mockRestore();
  });

  it("accepts a name of 120 characters from every allowed character", async () => {
    const b = tracker();
    expect(b.t.track("aZ09_.:-".repeat(15))).toBe(true);
    await vi.runAllTimersAsync();
    expect(b.fetched()).toHaveLength(1);
  });

  it("is retried and sent by beacon like a pageview", async () => {
    const b = tracker();
    b.fetch.mockResolvedValue(new Response(null, { status: 503 }));
    b.t.track("signup", { plan: "pro" });
    await vi.advanceTimersByTimeAsync(1000);
    expect(b.fetch).toHaveBeenCalledTimes(2);

    b.hide("pagehide");
    expect(b.beaconed()).toEqual([b.fetched()[0]]);
  });

  it("does not change which page counts as already viewed", async () => {
    const b = tracker();
    b.t.pageview();
    b.t.track("signup");
    b.win.history.pushState({}, "", "/checkout/done");
    await vi.runAllTimersAsync();
    expect(b.fetched().map((e) => e.name)).toEqual(["pageview", "signup"]);
  });

  it("types properties as the protocol allows them", () => {
    const b = tracker();
    // Checked by `pnpm typecheck`: each line below is a compile error.
    // @ts-expect-error a fourth level of objects is nesting_too_deep
    b.t.track("x", { a: { b: { c: { d: 1 } } } });
    // @ts-expect-error arrays hold scalars of one type
    b.t.track("x", { a: ["s", 1] });
    // @ts-expect-error arrays hold no objects
    b.t.track("x", { a: [{ b: 1 }] });
    // @ts-expect-error dates are not a property type; send an ISO string
    b.t.track("x", { at: new Date() });
    // @ts-expect-error revenue needs a currency
    b.t.track("x", {}, { revenue: { amount: "1" } });
  });
});

describe("opt-out flag", () => {
  it("sends nothing while the browser holds the flag, and again once it is removed", async () => {
    // GIVEN the site owner ran localStorage.setItem("openmetrics_ignore", "1") in this browser
    const b = browser("https://shop.example.com/");
    b.win.localStorage.setItem(IGNORE, "1");
    const tracker = createTracker({ key: KEY, api: "https://ingest.example.com", win: b.win, scroll: true });

    // WHEN
    tracker.pageview();
    expect(tracker.track("signup")).toBe(true);
    b.win.history.pushState({}, "", "/pricing");
    b.hide("pagehide");
    await vi.runAllTimersAsync();

    // THEN
    expect(b.fetch).not.toHaveBeenCalled();
    expect(b.sendBeacon).not.toHaveBeenCalled();
    expect(b.win.localStorage.getItem(IGNORE)).toBe("1");

    // WHEN the flag is removed, for example by the site's opt-in button
    b.win.localStorage.removeItem(IGNORE);
    tracker.track("signup");
    await vi.runAllTimersAsync();

    // THEN the page is hidden, so it goes out with sendBeacon
    expect(b.beaconed().map((event) => event.name)).toEqual(["signup"]);
  });

  it("stops at once when the flag is set during a visit", async () => {
    // GIVEN
    const b = start();
    await vi.runAllTimersAsync();

    // WHEN a visitor opts out on the site's privacy page
    b.win.localStorage.setItem(IGNORE, "true");
    b.win.history.pushState({}, "", "/next");
    await vi.runAllTimersAsync();

    // THEN only the first pageview went out
    expect(b.fetched().map((event) => event.url)).toEqual(["https://shop.example.com/"]);
  });

  it("keeps tracking when local storage cannot be read", async () => {
    // GIVEN a browser that blocks storage for the page
    const b = browser();
    Object.defineProperty(b.win, "localStorage", {
      get: () => {
        throw new DOMException("The operation is insecure.", "SecurityError");
      },
    });

    // WHEN
    createTracker({ key: KEY, api: "https://ingest.example.com", win: b.win }).pageview();
    await vi.runAllTimersAsync();

    // THEN
    expect(b.fetched().map((event) => event.name)).toEqual(["pageview"]);
  });

  it("ignores an empty flag", async () => {
    // GIVEN
    const b = browser();
    b.win.localStorage.setItem(IGNORE, "");

    // WHEN
    createTracker({ key: KEY, api: "https://ingest.example.com", win: b.win }).pageview();
    await vi.runAllTimersAsync();

    // THEN
    expect(b.fetch).toHaveBeenCalledTimes(1);
  });
});

describe("Do-Not-Track and Global Privacy Control", () => {
  /** A browser whose navigator reports the given signals. */
  function signalling(signals: { doNotTrack?: string | null; globalPrivacyControl?: boolean }) {
    const b = browser();
    for (const [name, value] of Object.entries(signals)) Object.defineProperty(b.win.navigator, name, { value, configurable: true });
    return b;
  }

  async function run(b: ReturnType<typeof browser>, dnt: boolean) {
    const tracker = createTracker({ key: KEY, api: "https://ingest.example.com", win: b.win, dnt });
    tracker.pageview();
    expect(tracker.track("signup")).toBe(true);
    b.hide("pagehide");
    await vi.runAllTimersAsync();
  }

  it.each([
    ["Do-Not-Track", { doNotTrack: "1" }],
    ["Global Privacy Control", { globalPrivacyControl: true }],
  ])("sends nothing from a browser with %s on when the site honours it", async (_, signals) => {
    // GIVEN
    const b = signalling(signals);

    // WHEN
    await run(b, true);

    // THEN
    expect(b.fetch).not.toHaveBeenCalled();
    expect(b.sendBeacon).not.toHaveBeenCalled();
  });

  it("sends as usual from such a browser when the site does not honour the signals", async () => {
    // GIVEN
    const b = signalling({ doNotTrack: "1", globalPrivacyControl: true });

    // WHEN
    await run(b, false);

    // THEN
    expect(b.fetched().map((event) => event.name)).toEqual(["pageview", "signup"]);
  });

  it.each([
    ["no signal", { doNotTrack: null, globalPrivacyControl: false }],
    ["Do-Not-Track off", { doNotTrack: "0" }],
  ])("sends as usual from a browser with %s when the site honours the signals", async (_, signals) => {
    // GIVEN
    const b = signalling(signals);

    // WHEN
    await run(b, true);

    // THEN
    expect(b.fetched().map((event) => event.name)).toEqual(["pageview", "signup"]);
  });

  it("honours the signals in a browser that blocks local storage", async () => {
    // GIVEN
    const b = signalling({ globalPrivacyControl: true });
    Object.defineProperty(b.win, "localStorage", {
      get: () => {
        throw new DOMException("The operation is insecure.", "SecurityError");
      },
    });

    // WHEN
    await run(b, true);

    // THEN
    expect(b.fetch).not.toHaveBeenCalled();
  });
});

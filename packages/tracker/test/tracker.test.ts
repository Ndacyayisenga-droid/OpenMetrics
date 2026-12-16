import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { createTracker, MAX_RETRIES } from "../src/tracker";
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

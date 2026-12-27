import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { browser } from "./helpers";

// The npm package's module (src/lib.ts): one tracker per page, started by init(). Each test loads a fresh module in a
// fresh window; every body sent is checked against the tracking protocol (helpers.parse).

type Lib = typeof import("../src/lib");

let page: ReturnType<typeof browser>;

async function load(url?: string): Promise<Lib> {
  vi.resetModules();
  page = browser(url);
  vi.stubGlobal("window", page.win);
  vi.stubGlobal("document", page.win.document);
  return import("../src/lib");
}

const OPTIONS = { key: "om_pk_abcdefghijklmnop", api: "https://ingest.example.com" };

beforeEach(() => {
  vi.spyOn(console, "warn").mockImplementation(() => {});
});
afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
  (globalThis as { DEBUG?: boolean }).DEBUG = false;
});

describe("init", () => {
  it("sends a pageview for the current page to the api with the key", async () => {
    // GIVEN
    const lib = await load("https://shop.example.com/pricing?plan=pro");

    // WHEN
    const started = lib.init(OPTIONS);

    // THEN
    expect(started).toBe(true);
    expect(lib.initialized()).toBe(true);
    expect(page.fetch.mock.calls[0]![0]).toBe("https://ingest.example.com/t/v1/events?key=om_pk_abcdefghijklmnop");
    expect(page.fetched()).toEqual([expect.objectContaining({ name: "pageview", url: "https://shop.example.com/pricing?plan=pro" })]);
  });

  it("starts once per page, so repeated calls (React strict mode, remounts) count one visit", async () => {
    // GIVEN
    const lib = await load();
    lib.init(OPTIONS);

    // WHEN
    const again = lib.init({ ...OPTIONS, key: "om_pk_otherotherother" });

    // THEN
    expect(again).toBe(false);
    expect(page.fetched()).toHaveLength(1);
    lib.track("signup");
    expect(page.fetch.mock.calls[1]![0]).toContain("om_pk_abcdefghijklmnop");
  });

  it("tracks single-page-app navigation", async () => {
    // GIVEN
    const lib = await load("https://shop.example.com/");
    lib.init(OPTIONS);

    // WHEN
    page.win.history.pushState({}, "", "/pricing");

    // THEN
    expect(page.fetched().map((event) => [event.name, event.url, event.referrer])).toEqual([
      ["pageview", "https://shop.example.com/", undefined],
      ["pageview", "https://shop.example.com/pricing", "https://shop.example.com/"],
    ]);
  });

  it("refuses to start without a key or an api", async () => {
    // GIVEN
    const lib = await load();

    // WHEN / THEN
    expect(lib.init({ key: "", api: OPTIONS.api })).toBe(false);
    expect(lib.init({ key: OPTIONS.key, api: "" })).toBe(false);
    expect(lib.initialized()).toBe(false);
    expect(page.fetch).not.toHaveBeenCalled();
    expect(console.warn).toHaveBeenCalledWith("Open Metrics: init needs a key and an api.");
  });

  it("warns when the tracking script is on the page too, but not for its stub", async () => {
    // GIVEN
    const lib = await load();
    Object.assign(page.win, { openmetrics: { q: [], track: () => true } });
    lib.init(OPTIONS);
    expect(console.warn).not.toHaveBeenCalled();

    // WHEN
    const other = await load();
    Object.assign(page.win, { openmetrics: { track: () => true } });
    other.init(OPTIONS);

    // THEN
    expect(console.warn).toHaveBeenCalledWith(expect.stringContaining("the tracking script is on this page too"));
  });

  it("passes the opt-ins on: downloads true means the default extensions", async () => {
    // GIVEN
    const lib = await load("https://shop.example.com/");
    lib.init({ ...OPTIONS, downloads: true, outbound: true });
    const link = (href: string) => {
      const a = page.win.document.createElement("a");
      a.href = href;
      page.win.document.body.append(a);
      a.dispatchEvent(new page.win.MouseEvent("click", { bubbles: true, cancelable: true }));
    };

    // WHEN
    link("https://shop.example.com/files/report.pdf");
    link("https://other.example.org/page");

    // THEN
    expect(page.fetched().slice(1).map((event) => [event.name, event.properties])).toEqual([
      ["file_download", { url: "https://shop.example.com/files/report.pdf" }],
      ["outbound_link", { url: "https://other.example.org/page" }],
    ]);
  });

  it("passes dnt on: a browser with Global Privacy Control sends nothing", async () => {
    // GIVEN
    const lib = await load("https://shop.example.com/");
    Object.defineProperty(page.win.navigator, "globalPrivacyControl", { value: true, configurable: true });

    // WHEN
    lib.init({ ...OPTIONS, dnt: true });
    lib.track("signup");
    await new Promise((resolve) => setTimeout(resolve, 0));

    // THEN
    expect(page.fetch).not.toHaveBeenCalled();
  });

  it("tracks only the listed extensions", async () => {
    // GIVEN
    const lib = await load("https://shop.example.com/");
    lib.init({ ...OPTIONS, downloads: ["zip"] });
    const a = page.win.document.createElement("a");
    a.href = "https://shop.example.com/report.pdf";
    page.win.document.body.append(a);

    // WHEN
    a.dispatchEvent(new page.win.MouseEvent("click", { bubbles: true, cancelable: true }));

    // THEN
    expect(page.fetched().map((event) => event.name)).toEqual(["pageview"]);
  });

  it("prints sends and ingest's answers with debug", async () => {
    // GIVEN: the package is built with the debug code (scripts/build.mjs)
    (globalThis as { DEBUG?: boolean }).DEBUG = true;
    const log = vi.spyOn(console, "log").mockImplementation(() => {});
    const lib = await load("https://shop.example.com/");

    // WHEN
    lib.init({ ...OPTIONS, debug: true });
    await vi.waitFor(() => expect(log).toHaveBeenCalledWith('Open Metrics: "pageview" accepted (202)'));

    // THEN
    expect(log).toHaveBeenCalledWith("Open Metrics: debug mode, key om_pk_abcdefghijklmnop, events go to https://ingest.example.com");
    expect(log).toHaveBeenCalledWith('Open Metrics: sending "pageview"', expect.any(Array));
  });

  it("prints nothing without debug", async () => {
    // GIVEN
    (globalThis as { DEBUG?: boolean }).DEBUG = true;
    const log = vi.spyOn(console, "log").mockImplementation(() => {});
    const lib = await load();

    // WHEN
    lib.init(OPTIONS);
    await vi.waitFor(() => expect(page.fetch).toHaveBeenCalled());
    await Promise.resolve();

    // THEN
    expect(log).not.toHaveBeenCalled();
  });
});

describe("track", () => {
  it("queues calls before init and sends them in order after the first pageview", async () => {
    // GIVEN
    const lib = await load("https://shop.example.com/");
    expect(lib.track("signup", { plan: "pro" })).toBe(true);
    expect(lib.track("purchase", {}, { revenue: { amount: "49.99", currency: "EUR" } })).toBe(true);
    expect(page.fetch).not.toHaveBeenCalled();

    // WHEN
    lib.init(OPTIONS);

    // THEN
    expect(page.fetched().map((event) => event.name)).toEqual(["pageview", "signup", "purchase"]);
    expect(page.fetched()[2]!.revenue).toEqual({ amount: "49.99", currency: "EUR" });
  });

  it("checks queued calls when they are sent", async () => {
    // GIVEN
    const lib = await load();
    lib.track("pageview");

    // WHEN
    lib.init(OPTIONS);

    // THEN
    expect(page.fetched().map((event) => event.name)).toEqual(["pageview"]);
    expect(console.warn).toHaveBeenCalledWith('Open Metrics: event "pageview" not sent: the name pageview is reserved.');
  });

  it("queues at most MAX_QUEUED calls", async () => {
    // GIVEN
    const lib = await load();
    for (let i = 0; i < lib.MAX_QUEUED; i++) expect(lib.track(`event_${i}`)).toBe(true);

    // WHEN
    const overflow = lib.track("one_too_many");
    lib.init(OPTIONS);

    // THEN
    expect(overflow).toBe(false);
    expect(page.fetched()).toHaveLength(lib.MAX_QUEUED + 1);
  });

  it("sends at once after init, and reports obvious mistakes", async () => {
    // GIVEN
    const lib = await load();
    lib.init(OPTIONS);

    // WHEN / THEN
    expect(lib.track("signup", { seats: 3 })).toBe(true);
    expect(lib.track("bad name")).toBe(false);
    expect(page.fetched().map((event) => event.name)).toEqual(["pageview", "signup"]);
  });
});

describe("pageview", () => {
  it("sends a pageview when the URL changed without the History API, and not twice for one page", async () => {
    // GIVEN
    const lib = await load("https://shop.example.com/");
    lib.pageview();
    expect(page.fetch).not.toHaveBeenCalled();
    lib.init(OPTIONS);

    // WHEN
    lib.pageview();
    page.win.location.hash = "#details";
    lib.pageview();

    // THEN
    expect(page.fetched()).toHaveLength(1);
  });
});

describe("on the server", () => {
  it("does nothing without a window", async () => {
    // GIVEN
    const lib = await load();
    vi.stubGlobal("window", undefined);

    // WHEN / THEN
    expect(lib.init(OPTIONS)).toBe(false);
    expect(lib.track("signup")).toBe(false);
    lib.pageview();
    expect(lib.initialized()).toBe(false);
  });
});

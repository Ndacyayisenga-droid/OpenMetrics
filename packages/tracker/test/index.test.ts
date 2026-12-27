import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { readFileSync } from "node:fs";
import { join } from "node:path";
import { parse } from "./helpers";

// The script entry reads its configuration from its own script tag (document.currentScript).
function scriptTag(attributes: Record<string, string>) {
  const script = document.createElement("script");
  for (const [name, value] of Object.entries(attributes)) script.setAttribute(name, value);
  Object.defineProperty(document, "currentScript", { value: script, configurable: true });
}

const fetch = vi.fn<(url: string, init: RequestInit) => Promise<Response>>();

beforeEach(() => {
  vi.resetModules();
  fetch.mockReset().mockResolvedValue(new Response(null, { status: 202 }));
  vi.stubGlobal("fetch", fetch);
});
afterEach(() => {
  vi.unstubAllGlobals();
  delete window.openmetrics;
});

describe("debug build", () => {
  afterEach(() => {
    (globalThis as { DEBUG?: boolean }).DEBUG = false;
    vi.restoreAllMocks();
  });

  it("prints its key and endpoint, every send and ingest's answer", async () => {
    // GIVEN
    (globalThis as { DEBUG?: boolean }).DEBUG = true;
    const log = vi.spyOn(console, "log").mockImplementation(() => {});
    const error = vi.spyOn(console, "error").mockImplementation(() => {});
    fetch.mockResolvedValue(
      new Response(JSON.stringify({ code: "origin_not_allowed", detail: "Add the hostname." }), { status: 403 }),
    );
    scriptTag({ src: "https://cdn.example.net/om.js", "data-key": "om_pk_abc", "data-api": "https://ingest.example.com" });

    // WHEN
    await import("../src/index");
    await new Promise((resolve) => setTimeout(resolve, 0));

    // THEN
    expect(log.mock.calls[0]).toEqual(["Open Metrics: debug build, key om_pk_abc, events go to https://ingest.example.com/t/v1/events"]);
    expect(log.mock.calls[1]![0]).toBe('Open Metrics: sending "pageview"');
    expect(error).toHaveBeenCalledWith('Open Metrics: "pageview" not accepted (403): origin_not_allowed: Add the hostname.');
  });

  it("prints nothing in the regular build", async () => {
    const log = vi.spyOn(console, "log").mockImplementation(() => {});
    scriptTag({ src: "https://cdn.example.net/om.js", "data-key": "om_pk_abc" });
    await import("../src/index");
    await new Promise((resolve) => setTimeout(resolve, 0));
    expect(fetch).toHaveBeenCalledTimes(1);
    expect(log).not.toHaveBeenCalled();
  });
});

describe("script tag", () => {
  it("sends to the script's origin with the key from data-key", async () => {
    scriptTag({ src: "https://cdn.example.net/v1/om.js", "data-key": "om_pk_abc" });
    await import("../src/index");

    expect(fetch).toHaveBeenCalledTimes(1);
    const [url, init] = fetch.mock.calls[0]!;
    expect(url).toBe("https://cdn.example.net/t/v1/events?key=om_pk_abc");
    expect(parse(init.body as string)).toEqual([
      expect.objectContaining({ name: "pageview", url: window.location.href }),
    ]);
  });

  it("sends to data-api when it is set", async () => {
    scriptTag({
      src: "https://cdn.example.net/om.js",
      "data-key": "om_pk_abc",
      "data-api": "https://stats.shop.example.com/om",
    });
    await import("../src/index");
    expect(fetch.mock.calls[0]![0]).toBe("https://stats.shop.example.com/om/t/v1/events?key=om_pk_abc");
  });

  it("offers window.openmetrics.track", async () => {
    scriptTag({ src: "https://cdn.example.net/om.js", "data-key": "om_pk_abc" });
    await import("../src/index");
    expect(window.openmetrics!.track("signup", { plan: "pro" })).toBe(true);

    expect(fetch).toHaveBeenCalledTimes(2);
    expect(parse(fetch.mock.calls[1]![1].body as string)).toEqual([
      expect.objectContaining({ name: "signup", properties: { plan: "pro" } }),
    ]);
  });

  it("sends the calls a page queued before the script loaded, after the pageview", async () => {
    // The stub from the README, run as a page's inline script would run it.
    const readme = readFileSync(join(import.meta.dirname, "../README.md"), "utf8");
    const stub = readme.split("\n").find((line) => line.includes("window.openmetrics = window.openmetrics ||"));
    new Function(stub!)();
    window.openmetrics!.track("signup");
    window.openmetrics!.track("purchase", {}, { revenue: { amount: "9", currency: "EUR" } });
    scriptTag({ src: "https://cdn.example.net/om.js", "data-key": "om_pk_abc" });
    await import("../src/index");

    expect(fetch.mock.calls.flatMap(([, init]) => parse(init.body as string)).map((e) => e.name)).toEqual([
      "pageview",
      "signup",
      "purchase",
    ]);
    expect(window.openmetrics).not.toHaveProperty("q");
  });

  it("turns on the opt-ins whose attributes are present, with data-downloads' own extensions", async () => {
    scriptTag({ src: "https://cdn.example.net/om.js", "data-key": "om_pk_abc", "data-outbound": "", "data-downloads": "CSV, zip" });
    await import("../src/index");
    const link = (href: string) => {
      const a = document.createElement("a");
      a.href = href;
      a.addEventListener("click", (e) => e.preventDefault());
      document.body.append(a);
      a.click();
    };
    link("https://github.com/example");
    link(window.location.origin + "/export.csv");
    link(window.location.origin + "/backup.zip");
    link(window.location.origin + "/manual.pdf");

    const names = fetch.mock.calls.flatMap(([, init]) => parse(init.body as string)).map((e) => e.name);
    expect(names).toEqual(["pageview", "outbound_link", "file_download", "file_download"]);
  });

  it("sends nothing and warns without data-key", async () => {
    const warn = vi.spyOn(console, "warn").mockImplementation(() => {});
    scriptTag({ src: "https://cdn.example.net/om.js" });
    await import("../src/index");
    expect(fetch).not.toHaveBeenCalled();
    expect(warn).toHaveBeenCalledWith(expect.stringContaining("data-key"));
  });
});

describe("data-dnt", () => {
  afterEach(() => {
    delete (navigator as { doNotTrack?: string }).doNotTrack;
  });

  it.each([
    ["with", { "data-dnt": "" }, 0],
    ["without", {}, 1],
  ])("%s the attribute, a browser with Do-Not-Track on sends %s pageviews", async (_, attributes, pageviews) => {
    // GIVEN
    Object.defineProperty(navigator, "doNotTrack", { value: "1", configurable: true });
    scriptTag({ src: "https://cdn.example.net/om.js", "data-key": "om_pk_abc", ...attributes });

    // WHEN
    await import("../src/index");
    await new Promise((resolve) => setTimeout(resolve, 0));

    // THEN
    expect(fetch).toHaveBeenCalledTimes(pageviews);
  });
});

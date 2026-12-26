import { afterEach, describe, expect, it, vi } from "vitest";
import { freshPage } from "../../sdk-react/test/helpers";

// @openmetrics/vue against the built tracker (the code that is published): each test loads the SDK and the tracker anew
// in a fresh page. The app is a stand-in, as the plugin does not use it; the package README's example runs with Vue.

const OPTIONS = { trackingKey: "om_pk_abcdefghijklmnop", api: "https://ingest.example.com" };

async function load(url?: string) {
  const page = freshPage(url);
  const sdk = await import("../src/index");
  return { page, sdk };
}

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe("OpenMetrics plugin", () => {
  it("starts the tracker with the tracking key, which sends the first pageview", async () => {
    // GIVEN
    const { page, sdk } = await load("https://shop.example.com/pricing?plan=pro");
    // WHEN
    sdk.OpenMetrics.install({}, OPTIONS);
    // THEN
    expect(page.fetch.mock.calls[0]![0]).toBe("https://ingest.example.com/t/v1/events?key=om_pk_abcdefghijklmnop");
    expect(page.fetched().map((event) => [event.name, event.url])).toEqual([["pageview", "https://shop.example.com/pricing?plan=pro"]]);
    expect(sdk.initialized()).toBe(true);
  });

  it("sends a pageview for each navigation through the History API, as Vue Router makes them", async () => {
    // GIVEN
    const { page, sdk } = await load("https://shop.example.com/");
    sdk.OpenMetrics.install({}, OPTIONS);
    // WHEN
    page.win.history.pushState({}, "", "/pricing");
    page.win.history.pushState({}, "", "/pricing?plan=pro");
    page.win.history.replaceState({}, "", "/pricing?plan=pro&currency=EUR");
    page.win.history.pushState({}, "", "/pricing?plan=pro&currency=EUR#faq");
    // THEN as the tracker counts pages: a replaced query (a filter) and a hash alone are not new pages
    expect(page.fetched().map((event) => event.url)).toEqual([
      "https://shop.example.com/",
      "https://shop.example.com/pricing",
      "https://shop.example.com/pricing?plan=pro",
    ]);
  });

  it("starts one tracker when it is installed twice", async () => {
    // GIVEN
    const { page, sdk } = await load();
    // WHEN
    sdk.OpenMetrics.install({}, OPTIONS);
    sdk.OpenMetrics.install({}, { ...OPTIONS, trackingKey: "om_pk_otherotherother" });
    // THEN
    expect(page.fetch).toHaveBeenCalledTimes(1);
  });

  it("passes the tracker's other settings on", async () => {
    // GIVEN
    const log = vi.spyOn(console, "log").mockImplementation(() => undefined);
    const { sdk } = await load();
    // WHEN
    sdk.OpenMetrics.install({}, { ...OPTIONS, debug: true });
    // THEN
    expect(log).toHaveBeenCalledWith("Open Metrics: debug mode, key om_pk_abcdefghijklmnop, events go to https://ingest.example.com");
  });

  it("does nothing on the server", async () => {
    // GIVEN no window, as in server rendering
    const { page, sdk } = await load();
    vi.stubGlobal("window", undefined);
    vi.stubGlobal("document", undefined);
    // WHEN
    sdk.OpenMetrics.install({}, OPTIONS);
    // THEN
    expect(page.fetch).not.toHaveBeenCalled();
    expect(sdk.initialized()).toBe(false);
  });
});

describe("useTrack", () => {
  it("sends custom events, and queues the ones made before the plugin started until the first pageview", async () => {
    // GIVEN
    const { page, sdk } = await load("https://shop.example.com/checkout");
    const track = sdk.useTrack();
    // WHEN
    track("checkout.started");
    sdk.OpenMetrics.install({}, OPTIONS);
    track("purchase", { plan: "pro" }, { revenue: { amount: "49.99", currency: "EUR" } });
    // THEN
    expect(page.fetched().map((event) => [event.name, event.properties, event.revenue])).toEqual([
      ["pageview", undefined, undefined],
      ["checkout.started", undefined, undefined],
      ["purchase", { plan: "pro" }, { amount: "49.99", currency: "EUR" }],
    ]);
    expect(track).toBe(sdk.track);
  });
});

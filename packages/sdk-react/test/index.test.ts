import { afterEach, describe, expect, it, vi } from "vitest";
import { freshPage } from "./helpers";

// @openmetrics/react against the built tracker (the code that is published): each test loads React, the SDK and the
// tracker anew in a fresh page.

const OPTIONS = { trackingKey: "om_pk_abcdefghijklmnop", api: "https://ingest.example.com" };

async function load(url?: string) {
  const page = freshPage(url);
  const React = await import("react");
  const { act, render, cleanup } = await import("@testing-library/react");
  const { renderToString } = await import("react-dom/server");
  const sdk = await import("../src/index");
  return { page, React, act, render, cleanup, renderToString, sdk };
}

let cleanups: (() => void)[] = [];

afterEach(() => {
  cleanups.forEach((cleanup) => cleanup());
  cleanups = [];
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe("OpenMetricsProvider", () => {
  it("sends one pageview when it mounts, also in strict mode", async () => {
    // GIVEN
    const { page, React, render, cleanup, sdk } = await load("https://shop.example.com/pricing");
    cleanups.push(cleanup);

    // WHEN
    render(
      React.createElement(React.StrictMode, null, React.createElement(sdk.OpenMetricsProvider, OPTIONS, React.createElement("p", null, "Shop"))),
    );

    // THEN
    expect(page.fetch.mock.calls[0]![0]).toBe("https://ingest.example.com/t/v1/events?key=om_pk_abcdefghijklmnop");
    expect(page.fetched().map((event) => [event.name, event.url])).toEqual([["pageview", "https://shop.example.com/pricing"]]);
    expect(page.win.document.body.textContent).toBe("Shop");
    expect(sdk.initialized()).toBe(true);
  });

  it("sends events of children's effects, which run before its own, after the first pageview", async () => {
    // GIVEN
    const { page, React, render, cleanup, sdk } = await load();
    cleanups.push(cleanup);
    function Signup() {
      const track = sdk.useTrack();
      React.useEffect(() => {
        track("signup_viewed", { plan: "pro" });
      }, [track]);
      return null;
    }

    // WHEN
    render(React.createElement(sdk.OpenMetricsProvider, OPTIONS, React.createElement(Signup)));

    // THEN
    expect(page.fetched().map((event) => [event.name, event.properties])).toEqual([
      ["pageview", undefined],
      ["signup_viewed", { plan: "pro" }],
    ]);
  });

  it("tracks navigation through the History API", async () => {
    // GIVEN
    const { page, React, render, cleanup, sdk } = await load("https://shop.example.com/");
    cleanups.push(cleanup);
    render(React.createElement(sdk.OpenMetricsProvider, OPTIONS));

    // WHEN: what a router does
    page.win.history.pushState({}, "", "/checkout");

    // THEN
    expect(page.fetched().map((event) => event.url)).toEqual(["https://shop.example.com/", "https://shop.example.com/checkout"]);
  });

  it("reads its settings once", async () => {
    // GIVEN
    const { page, React, render, cleanup, sdk } = await load();
    cleanups.push(cleanup);
    const { rerender } = render(React.createElement(sdk.OpenMetricsProvider, OPTIONS));

    // WHEN
    rerender(React.createElement(sdk.OpenMetricsProvider, { ...OPTIONS, trackingKey: "om_pk_otherotherother" }));
    sdk.track("signup");

    // THEN
    expect(page.fetch.mock.calls.map(([url]) => url)).toEqual([
      "https://ingest.example.com/t/v1/events?key=om_pk_abcdefghijklmnop",
      "https://ingest.example.com/t/v1/events?key=om_pk_abcdefghijklmnop",
    ]);
  });

  it("prints to the console only with debug", async () => {
    // GIVEN
    const { page, React, render, cleanup, sdk } = await load();
    cleanups.push(cleanup);
    const log = vi.spyOn(console, "log").mockImplementation(() => {});
    render(React.createElement(sdk.OpenMetricsProvider, OPTIONS));
    await vi.waitFor(() => expect(page.fetch).toHaveBeenCalled());
    await new Promise((resolve) => setTimeout(resolve, 0));
    expect(log).not.toHaveBeenCalled();

    // WHEN
    const debugging = await load();
    cleanups.push(debugging.cleanup);
    debugging.render(debugging.React.createElement(debugging.sdk.OpenMetricsProvider, { ...OPTIONS, debug: true }));

    // THEN
    await vi.waitFor(() => expect(log).toHaveBeenCalledWith('Open Metrics: "pageview" accepted (202)'));
  });

  it("renders on the server without sending anything", async () => {
    // GIVEN
    const { page, React, renderToString, sdk } = await load();

    // WHEN
    const html = renderToString(React.createElement(sdk.OpenMetricsProvider, OPTIONS, React.createElement("p", null, "Shop")));

    // THEN
    expect(html).toBe("<p>Shop</p>");
    expect(page.fetch).not.toHaveBeenCalled();
    expect(sdk.initialized()).toBe(false);
  });
});

describe("useOpenMetrics", () => {
  it("starts the tracker without a provider and passes the opt-ins on", async () => {
    // GIVEN
    const { page, React, render, cleanup, sdk } = await load("https://shop.example.com/");
    cleanups.push(cleanup);
    function App() {
      sdk.useOpenMetrics({ key: OPTIONS.trackingKey, api: OPTIONS.api, outbound: true });
      return React.createElement("a", { href: "https://other.example.org/" }, "Partner");
    }
    render(React.createElement(App));

    // WHEN
    page.win.document.querySelector("a")!.dispatchEvent(new page.win.MouseEvent("click", { bubbles: true, cancelable: true }));

    // THEN
    expect(page.fetched().map((event) => [event.name, event.properties])).toEqual([
      ["pageview", undefined],
      ["outbound_link", { url: "https://other.example.org/" }],
    ]);
  });
});

describe("track", () => {
  it("sends revenue, and refuses obvious mistakes", async () => {
    // GIVEN
    const { page, React, render, cleanup, sdk } = await load();
    cleanups.push(cleanup);
    vi.spyOn(console, "warn").mockImplementation(() => {});
    render(React.createElement(sdk.OpenMetricsProvider, OPTIONS));

    // WHEN
    const sent = sdk.track("purchase", { order: "1042" }, { revenue: { amount: "49.99", currency: "EUR" } });
    const refused = sdk.track("purchase", {}, { revenue: { amount: "49.99", currency: "eur" } });

    // THEN
    expect([sent, refused]).toEqual([true, false]);
    expect(page.fetched()[1]!.revenue).toEqual({ amount: "49.99", currency: "EUR" });
    expect(page.fetched()).toHaveLength(2);
  });
});

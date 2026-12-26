import { afterEach, describe, expect, it, vi } from "vitest";
import { freshPage } from "../../sdk-react/test/helpers";

// @openmetrics/next against the built tracker, with next/navigation mocked: the route the component sees is `route`,
// and the URL is the page's. Each test loads React, the SDK and the tracker anew in a fresh page.

const OPTIONS = { trackingKey: "om_pk_abcdefghijklmnop", api: "https://ingest.example.com" };

const route = { pathname: "/", search: "" };

async function load(url = "https://shop.example.com/") {
  const page = freshPage(url);
  const current = new URL(url);
  route.pathname = current.pathname;
  route.search = current.search.slice(1);
  vi.doMock("next/navigation.js", () => ({
    usePathname: () => route.pathname,
    useSearchParams: () => new URLSearchParams(route.search),
  }));
  const React = await import("react");
  const { render, cleanup } = await import("@testing-library/react");
  const { renderToString } = await import("react-dom/server");
  const sdk = await import("../src/index");
  cleanups.push(cleanup);
  /** The component, as a new element each time, so a re-render runs it like a route change does in Next.js. */
  const element = () => React.createElement(sdk.OpenMetrics, { ...OPTIONS });
  /** Changes the URL like a router that does not go through the tracker's History API wrapper, then re-renders. */
  const navigate = (path: string, rerender: (element: React.ReactElement) => void) => {
    page.win.History.prototype.pushState.call(page.win.history, {}, "", path);
    const next = new URL(path, page.win.location.href);
    route.pathname = next.pathname;
    route.search = next.search.slice(1);
    rerender(element());
  };
  return { page, React, render, renderToString, sdk, element, navigate };
}

let cleanups: (() => void)[] = [];

afterEach(() => {
  cleanups.forEach((cleanup) => cleanup());
  cleanups = [];
  vi.doUnmock("next/navigation.js");
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe("OpenMetrics", () => {
  it("sends one pageview when it mounts, also in strict mode, and renders nothing", async () => {
    // GIVEN
    const { page, React, render, sdk } = await load("https://shop.example.com/pricing?plan=pro");

    // WHEN
    const { container } = render(React.createElement(React.StrictMode, null, React.createElement(sdk.OpenMetrics, OPTIONS)));

    // THEN
    expect(page.fetch.mock.calls[0]![0]).toBe("https://ingest.example.com/t/v1/events?key=om_pk_abcdefghijklmnop");
    expect(page.fetched().map((event) => [event.name, event.url])).toEqual([["pageview", "https://shop.example.com/pricing?plan=pro"]]);
    expect(container.innerHTML).toBe("");
  });

  it("sends a pageview for a route change that bypasses the History API wrapper", async () => {
    // GIVEN
    const { page, render, element, navigate } = await load();
    const { rerender } = render(element());

    // WHEN
    navigate("/checkout", rerender);

    // THEN
    expect(page.fetched().map((event) => [event.url, event.referrer])).toEqual([
      ["https://shop.example.com/", undefined],
      ["https://shop.example.com/checkout", "https://shop.example.com/"],
    ]);
  });

  it("counts a route change that the tracker saw through the History API once", async () => {
    // GIVEN
    const { page, render, element } = await load();
    const { rerender } = render(element());

    // WHEN: the router calls history.pushState, then the route hooks change
    page.win.history.pushState({}, "", "/checkout");
    route.pathname = "/checkout";
    rerender(element());

    // THEN
    expect(page.fetched().map((event) => event.url)).toEqual(["https://shop.example.com/", "https://shop.example.com/checkout"]);
  });

  it("sends a pageview when only the query changes", async () => {
    // GIVEN
    const { page, render, element, navigate } = await load("https://shop.example.com/search?q=shoes");
    const { rerender } = render(element());

    // WHEN: and a re-render without a route change sends nothing
    navigate("/search?q=boots", rerender);
    rerender(element());

    // THEN
    expect(page.fetched().map((event) => event.url)).toEqual([
      "https://shop.example.com/search?q=shoes",
      "https://shop.example.com/search?q=boots",
    ]);
  });

  it("renders on the server without sending anything", async () => {
    // GIVEN
    const { page, React, renderToString, sdk } = await load();

    // WHEN
    const html = renderToString(React.createElement(sdk.OpenMetrics, OPTIONS));

    // THEN
    expect(html).toBe("<!--$--><!--/$-->");
    expect(page.fetch).not.toHaveBeenCalled();
    expect(sdk.initialized()).toBe(false);
  });
});

describe("track", () => {
  it("sends custom events through the started tracker", async () => {
    // GIVEN
    const { page, React, render, sdk } = await load();
    render(React.createElement(sdk.OpenMetrics, OPTIONS));

    // WHEN
    sdk.track("signup", { plan: "pro" });

    // THEN
    expect(page.fetched().map((event) => [event.name, event.properties])).toEqual([
      ["pageview", undefined],
      ["signup", { plan: "pro" }],
    ]);
  });
});

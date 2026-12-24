import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { createTracker, DOWNLOADS, type TrackerOptions } from "../src/tracker";
import { browser } from "./helpers";

// The opt-ins of feature T3 and A7: outbound links, file downloads, 404 pages and scroll depth.

type OptIns = Pick<TrackerOptions, "outbound" | "downloads" | "notFound" | "scroll">;

function start(optIns: OptIns = {}, url = "https://shop.example.com/pricing?plan=pro") {
  const b = browser(url);
  const tracker = createTracker({ key: "om_pk_test_1234", api: "https://ingest.example.com", win: b.win, ...optIns });
  tracker.pageview();
  return { ...b, tracker };
}

/** Adds a link to the page and clicks it, or the element inside it, with the given event. */
function click(b: ReturnType<typeof start>, href: string, type: "click" | "auxclick" = "click", inner = false) {
  const doc = b.win.document;
  const link = doc.createElement("a");
  link.href = href;
  const span = doc.createElement("span");
  link.append(span);
  doc.body.append(link);
  // Navigation is not what is tested: a cancelled click keeps jsdom on the page.
  link.addEventListener("click", (e) => e.preventDefault());
  (inner ? span : link).dispatchEvent(new b.win.MouseEvent(type, { bubbles: true, cancelable: true, button: type == "auxclick" ? 1 : 0 }));
}

/** The page's height and the visitor's scroll position, then a scroll event. */
function scrollTo(b: ReturnType<typeof start>, y: number, height = 4000, viewport = 1000) {
  Object.defineProperty(b.win.document.documentElement, "scrollHeight", { value: height, configurable: true });
  Object.defineProperty(b.win, "innerHeight", { value: viewport, configurable: true });
  Object.defineProperty(b.win, "scrollY", { value: y, configurable: true });
  b.win.dispatchEvent(new b.win.Event("scroll"));
}

/** The events other than pageviews, as name, URL and properties. */
const sent = (events: { name: string; url: string; properties?: unknown }[]) =>
  events.filter((e) => e.name != "pageview").map(({ name, url, properties }) => ({ name, url, properties }));

beforeEach(() => vi.useFakeTimers());
afterEach(() => vi.useRealTimers());

describe("opt-ins off", () => {
  it("send nothing but pageviews by default", async () => {
    const b = start();
    b.win.performance.getEntriesByType = () => [{ responseStatus: 404 }] as never;
    click(b, "https://github.com/example");
    click(b, "https://shop.example.com/files/manual.pdf");
    scrollTo(b, 3000);
    b.hide("pagehide");
    await vi.runAllTimersAsync();

    expect([...b.fetched(), ...b.beaconed()].map((e) => e.name)).toEqual(["pageview"]);
  });
});

describe("outbound links", () => {
  it("sends outbound_link with the link's origin and path, without its query or hash", async () => {
    const b = start({ outbound: true });
    click(b, "https://github.com/example/repo?tab=readme#install");
    await vi.runAllTimersAsync();

    expect(sent(b.fetched())).toEqual([
      { name: "outbound_link", url: "https://shop.example.com/pricing?plan=pro", properties: { url: "https://github.com/example/repo" } },
    ]);
  });

  it("counts a middle click and a click on an element inside the link", async () => {
    const b = start({ outbound: true });
    click(b, "https://github.com/a", "auxclick");
    click(b, "http://news.example.org/b", "click", true);
    await vi.runAllTimersAsync();

    expect(sent(b.fetched()).map((e) => e.properties)).toEqual([{ url: "https://github.com/a" }, { url: "http://news.example.org/b" }]);
  });

  it("ignores links to the same host and links that are not http, but counts another subdomain", async () => {
    const b = start({ outbound: true });
    click(b, "https://shop.example.com/about");
    click(b, "/pricing");
    click(b, "mailto:hello@example.com");
    click(b, "tel:+491234");
    click(b, "https://blog.example.com/");
    await vi.runAllTimersAsync();

    expect(sent(b.fetched())).toEqual([
      { name: "outbound_link", url: "https://shop.example.com/pricing?plan=pro", properties: { url: "https://blog.example.com/" } },
    ]);
  });
});

describe("file downloads", () => {
  it("sends file_download for the default extensions, in any case, on this site or another", async () => {
    const b = start({ downloads: DOWNLOADS, outbound: true });
    click(b, "https://shop.example.com/files/Manual.PDF?v=2");
    click(b, "https://cdn.example.net/app.dmg");
    click(b, "https://shop.example.com/report.html");
    await vi.runAllTimersAsync();

    // A download from another host is a download, not an outbound link as well.
    expect(sent(b.fetched())).toEqual([
      { name: "file_download", url: "https://shop.example.com/pricing?plan=pro", properties: { url: "https://shop.example.com/files/Manual.PDF" } },
      { name: "file_download", url: "https://shop.example.com/pricing?plan=pro", properties: { url: "https://cdn.example.net/app.dmg" } },
    ]);
  });

  it("tracks only the extensions given", async () => {
    const b = start({ downloads: ["csv"] });
    click(b, "https://shop.example.com/export.csv");
    click(b, "https://shop.example.com/manual.pdf");
    click(b, "https://github.com/example");
    await vi.runAllTimersAsync();

    expect(sent(b.fetched()).map((e) => [e.name, e.properties])).toEqual([["file_download", { url: "https://shop.example.com/export.csv" }]]);
  });
});

describe("404 pages", () => {
  it("sends 404 with the path after the first pageview when the browser reports status 404", async () => {
    const b = browser("https://shop.example.com/old-page?ref=mail");
    b.win.performance.getEntriesByType = ((type: string) => (type == "navigation" ? [{ responseStatus: 404 }] : [])) as never;
    const tracker = createTracker({ key: "om_pk_test_1234", api: "https://ingest.example.com", win: b.win, notFound: true });
    tracker.pageview();
    // A single-page-app navigation afterwards is not the page that failed.
    b.win.history.pushState({}, "", "/");
    tracker.pageview();
    await vi.runAllTimersAsync();

    expect(b.fetched().map((e) => e.name)).toEqual(["pageview", "404", "pageview"]);
    expect(sent(b.fetched())).toEqual([{ name: "404", url: "https://shop.example.com/old-page?ref=mail", properties: { path: "/old-page" } }]);
  });

  it.each([200, undefined])("sends nothing for status %s", async (status) => {
    const b = browser();
    b.win.performance.getEntriesByType = (() => [{ responseStatus: status }]) as never;
    createTracker({ key: "om_pk_test_1234", api: "https://ingest.example.com", win: b.win, notFound: true }).pageview();
    await vi.runAllTimersAsync();

    expect(b.fetched().map((e) => e.name)).toEqual(["pageview"]);
  });
});

describe("scroll depth", () => {
  it("sends the deepest quarter reached when the page is hidden, once per depth", async () => {
    const b = start({ scroll: true });
    scrollTo(b, 1200); // 2,200 of 4,000 px seen: 55 %
    scrollTo(b, 500); // scrolling back up keeps the deepest
    b.hide("visibilitychange");
    b.hide("pagehide");
    await vi.runAllTimersAsync();

    expect(sent(b.beaconed())).toEqual([{ name: "scroll_depth", url: "https://shop.example.com/pricing?plan=pro", properties: { depth: 50 } }]);
  });

  it("sends 100 at the bottom of the page", async () => {
    const b = start({ scroll: true });
    scrollTo(b, 3000);
    b.hide("pagehide");

    expect(sent(b.beaconed()).map((e) => e.properties)).toEqual([{ depth: 100 }]);
  });

  it("sends nothing when the visitor did not scroll, or scrolled less than a quarter", async () => {
    const b = start({ scroll: true });
    b.hide("pagehide");
    const c = start({ scroll: true });
    scrollTo(c, 0, 8000); // 1,000 of 8,000 px: 12.5 %
    c.hide("pagehide");
    await vi.runAllTimersAsync();

    expect([...b.beaconed(), ...c.beaconed()]).toEqual([]);
  });

  it("sends the depth of the page left on a single-page-app navigation, with that page's URL", async () => {
    const b = start({ scroll: true });
    scrollTo(b, 2000); // 75 %
    b.win.history.pushState({}, "", "/docs");
    await vi.runAllTimersAsync();

    expect(b.fetched().map((e) => [e.name, e.url, e.properties])).toEqual([
      ["pageview", "https://shop.example.com/pricing?plan=pro", undefined],
      ["scroll_depth", "https://shop.example.com/pricing?plan=pro", { depth: 75 }],
      ["pageview", "https://shop.example.com/docs", undefined],
    ]);

    // The new page starts again at no depth.
    b.hide("pagehide");
    expect(b.beaconed()).toEqual([]);
  });
});

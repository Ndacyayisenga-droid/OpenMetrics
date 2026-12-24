import { readFileSync } from "node:fs";
import { join } from "node:path";
import { expect, test, type Page, type Request } from "@playwright/test";

// The tracker's opt-ins (packages/tracker, data-outbound, data-downloads, data-404, data-scroll) in a real browser:
// a website and an ingest API answered by the test, with the latest release of the script, as a snippet loads it.

const releases = join(process.cwd(), "../../packages/tracker/releases");
const latest = JSON.parse(readFileSync(join(releases, "latest.json"), "utf8")) as { file: string };
const script = readFileSync(join(releases, latest.file), "utf8");

const SHOP = "https://shop.example.test";
const INGEST = "https://ingest.example.test";

interface Sent {
  name: string;
  url: string;
  properties?: Record<string, unknown>;
}

/** Serves the website (with `body` and the status) and the script, and collects the events sent to ingest. */
async function website(page: Page, attributes: string, body: string, status = 200) {
  const events: Sent[] = [];
  await page.route(`${INGEST}/**`, async (route) => {
    const request: Request = route.request();
    if (request.method() === "POST") events.push(...(JSON.parse(request.postData() ?? "{}") as { events: Sent[] }).events);
    await route.fulfill({ status: 202, headers: { "Access-Control-Allow-Origin": SHOP } });
  });
  await page.route(`${SHOP}/om.js`, (route) => route.fulfill({ contentType: "text/javascript", body: script }));
  await page.route(`${SHOP}/**`, (route) =>
    route.request().url().endsWith("/om.js")
      ? route.fallback()
      : route.fulfill({
          status,
          contentType: "text/html",
          body: `<!doctype html><html lang="en"><head><title>Shop</title>
            <script defer src="${SHOP}/om.js" data-key="om_pk_test" data-api="${INGEST}" ${attributes}></script>
            </head><body>${body}</body></html>`,
        }),
  );
  await page.route("https://other.example.test/**", (route) => route.fulfill({ contentType: "text/html", body: "<p>Elsewhere</p>" }));
  return events;
}

const names = (events: Sent[]) => events.map((event) => event.name);

test("sends outbound links and downloads only with their attributes", async ({ page }) => {
  const events = await website(
    page,
    'data-outbound data-downloads="pdf"',
    `<a href="${SHOP}/files/guide.pdf?v=1" download>Guide</a> <a href="https://other.example.test/page?ref=shop">Other</a>`,
  );
  await page.goto(`${SHOP}/pricing`);
  await expect.poll(() => names(events)).toEqual(["pageview"]);

  await page.getByRole("link", { name: "Guide" }).click();
  await expect.poll(() => names(events)).toEqual(["pageview", "file_download"]);
  await page.getByRole("link", { name: "Other" }).click();
  await expect(page.getByText("Elsewhere")).toBeVisible();

  await expect.poll(() => events.slice(1)).toEqual([
    expect.objectContaining({ name: "file_download", url: `${SHOP}/pricing`, properties: { url: `${SHOP}/files/guide.pdf` } }),
    expect.objectContaining({ name: "outbound_link", url: `${SHOP}/pricing`, properties: { url: "https://other.example.test/page" } }),
  ]);
});

test("sends nothing but the pageview without the attributes", async ({ page }) => {
  const events = await website(page, "", `<a href="https://other.example.test/page">Other</a>`, 404);
  await page.goto(`${SHOP}/missing`);
  await expect.poll(() => names(events)).toEqual(["pageview"]);

  await page.getByRole("link", { name: "Other" }).click();
  await expect(page.getByText("Elsewhere")).toBeVisible();

  expect(names(events)).toEqual(["pageview"]);
});

test("sends 404 for a page answered with status 404", async ({ page }) => {
  const events = await website(page, "data-404", "<h1>Not found</h1>", 404);
  await page.goto(`${SHOP}/old-page`);

  await expect.poll(() => events).toEqual([
    expect.objectContaining({ name: "pageview", url: `${SHOP}/old-page` }),
    expect.objectContaining({ name: "404", url: `${SHOP}/old-page`, properties: { path: "/old-page" } }),
  ]);
});

test("sends the scroll depth by beacon when the visitor hides the page", async ({ page }) => {
  // Playwright does not see beacons, so the page records them; and the tab is hidden as a switch to another tab would.
  await page.addInitScript(() => {
    const beacons: string[] = [];
    Object.assign(window, { beacons });
    navigator.sendBeacon = (_url, data) => beacons.push(String(data)) > 0;
  });
  const events = await website(page, "data-scroll", `<div style="height: 4000px">Long page</div>`);
  await page.goto(`${SHOP}/blog/post`);
  await expect.poll(() => names(events)).toEqual(["pageview"]);

  await page.mouse.wheel(0, 10_000);
  await expect.poll(() => page.evaluate(() => window.scrollY)).toBeGreaterThan(0);
  await page.evaluate(() => {
    Object.defineProperty(document, "visibilityState", { get: () => "hidden", configurable: true });
    document.dispatchEvent(new Event("visibilitychange"));
  });

  const beacons = await page.evaluate(() => (window as unknown as { beacons: string[] }).beacons);
  expect(beacons.flatMap((body) => (JSON.parse(body) as { events: Sent[] }).events)).toEqual([
    expect.objectContaining({ name: "scroll_depth", url: `${SHOP}/blog/post`, properties: { depth: 100 } }),
  ]);
});

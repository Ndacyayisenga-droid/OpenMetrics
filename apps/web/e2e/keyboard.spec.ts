import { expect, test, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";

// Keyboard-only use of the Phase 1 pages (#82) against the mock API: a skip link first, then every Tab stop
// shows where the focus is, and charts have a name and their values in a table for screen readers.

const SEED_SITE = "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01";
// The Phase 1 pages, and the main journeys of the commercial launch (#402): reports, billing, settings with team,
// notifications and data, the notification centre's pages, and the pages a user is sent to before the dashboard.
const PAGES = [
  "/",
  "/onboarding",
  "/websites",
  `/websites/${SEED_SITE}/settings`,
  "/billing",
  "/settings",
  "/settings?tab=team",
  "/settings?tab=notifications",
  "/settings?tab=data",
  "/settings?tab=privacy",
  "/reports",
  "/goals",
  "/funnels",
  "/events",
  "/explorer",
  "/terms",
  "/mfa-required",
  "/docs",
  "/docs/installation",
  "/docs/support",
];

/** Tabs through the page until the focus comes back round; returns the stops without a visible focus indicator. */
async function stopsWithoutFocusIndicator(page: Page): Promise<{ stops: number; missing: string[] }> {
  const missing: string[] = [];
  let stops = 0;
  for (; stops < 200; stops++) {
    await page.keyboard.press("Tab");
    const stop = await page.evaluate(() => {
      const element = document.activeElement as HTMLElement | null;
      if (!element || element === document.body) return { done: true };
      if (element.dataset.keyboardSeen) return { done: true };
      element.dataset.keyboardSeen = "1";
      const style = getComputedStyle(element);
      const box = element.getBoundingClientRect();
      const indicator =
        (style.outlineStyle !== "none" && parseFloat(style.outlineWidth) > 0) || (style.boxShadow !== "" && style.boxShadow !== "none");
      const name = (element.getAttribute("aria-label") ?? element.textContent ?? "").trim().replace(/\s+/g, " ").slice(0, 40);
      return { done: false, ok: indicator && box.width > 0 && box.height > 0, label: `<${element.tagName.toLowerCase()}> ${name}` };
    });
    if (stop.done) break;
    if (!stop.ok) missing.push(stop.label!);
  }
  return { stops, missing };
}

// Pages without the dashboard's navigation, so there is no block to skip (WCAG 2.4.1); the Tab-stop check still runs.
const WITHOUT_NAVIGATION = new Set(["/terms", "/mfa-required"]);

for (const path of PAGES) {
  test(`${path}: the skip link comes first and moves the focus to the page`, async ({ page }) => {
    test.skip(WITHOUT_NAVIGATION.has(path), "no navigation to skip");
    await page.goto(path);
    await expect(page.getByRole("main")).toBeVisible();

    await page.keyboard.press("Tab");
    const skip = page.getByRole("link", { name: t("nav.skipToMain") });
    await expect(skip).toBeFocused();
    await expect(skip).toBeInViewport();
    await page.keyboard.press("Enter");
    await expect(page.getByRole("main")).toBeFocused();
  });

  test(`${path}: every Tab stop shows where the focus is`, async ({ page }) => {
    await page.goto(path);
    await expect(page.getByRole("main")).toBeVisible();
    await page.waitForLoadState("networkidle");

    const { stops, missing } = await stopsWithoutFocusIndicator(page);
    expect(stops, "Tab stops").toBeGreaterThan(WITHOUT_NAVIGATION.has(path) ? 1 : 3);
    expect(missing, "Tab stops without a visible focus indicator").toEqual([]);
  });
}

test("the sign-in page can be used with the keyboard", async ({ page, baseURL }) => {
  await page.context().addCookies([{ name: "om_fixtures_signed_out", value: "1", url: baseURL! }]);
  await page.goto("/login");

  // A Tab pressed while the page is still hydrating can lose the focus, so start again from the page until it lands.
  const button = page.getByRole("button", { name: t("auth.signIn.button") });
  await expect(async () => {
    await page.evaluate(() => (document.activeElement as HTMLElement | null)?.blur());
    await page.keyboard.press("Tab");
    await expect(button).toBeFocused({ timeout: 1_000 });
  }).toPass();
  const { missing } = await stopsWithoutFocusIndicator(page);
  expect(missing).toEqual([]);
});

for (const path of ["/", "/billing"]) {
  test(`${path}: every chart has a name and its values in a table`, async ({ page }) => {
    await page.goto(path);
    const charts = page.getByRole("application");
    await expect(charts.first()).toBeVisible();

    for (const chart of await charts.all()) {
      const name = await chart.evaluate((element) => element.querySelector("title")?.textContent ?? "");
      expect(name, "chart name").not.toBe("");
      const rows = page.getByRole("table", { name }).getByRole("row");
      expect(await rows.count(), `rows of the table "${name}"`).toBeGreaterThan(1);
    }
  });
}

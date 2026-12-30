import AxeBuilder from "@axe-core/playwright";
import { expect, test } from "@playwright/test";
import { t } from "../src/lib/messages";

// The Event Explorer against the mock API: 60 seeded events of the mock site, the newest received at 21:58:02 UTC on
// Dec 31, 2026 (22:58:02 on the site's Berlin clock), the contract's example diagnostics, and a generated live stream
// with a new event every two seconds (src/mocks/explorer.ts, src/mocks/explorer-stream.ts).

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

async function seriousViolations(page: import("@playwright/test").Page) {
  // A URL change re-renders the page, and Next.js can leave <title> empty for a moment: scan once it is back.
  await expect(page).toHaveTitle(/\S/);
  const axe = await new AxeBuilder({ page }).withTags(WCAG_TAGS).analyze();
  return axe.violations.filter((v) => v.impact === "serious" || v.impact === "critical");
}

test("opens the Explorer from the navigation, lists stored events and adds live ones", async ({ page, isMobile }) => {
  await page.goto("/");
  if (isMobile) await page.getByRole("button", { name: t("nav.openMenu") }).click();
  await page.getByRole("navigation", { name: "Primary" }).getByRole("link", { name: t("explorerPage.title") }).click();

  await expect(page).toHaveURL(/\/explorer/);
  await expect(page.getByRole("heading", { name: t("explorerPage.title"), level: 1 })).toBeVisible();
  const rows = page.getByRole("table").locator("tbody tr");
  await expect(rows).toHaveCount(50);
  await expect(rows.first()).toContainText("22:58:02");
  await expect(page.getByRole("button", { name: t("explorerPage.loadOlder") })).toBeVisible();

  // The stream opens and the generated events arrive at the top.
  await expect(page.getByRole("status").filter({ hasText: t("explorerPage.status.live") })).toBeVisible();
  await expect(rows).toHaveCount(51, { timeout: 10_000 });
  await expect(rows.first()).not.toContainText("22:58:02");

  // Paused, new events wait.
  await page.getByRole("button", { name: t("explorerPage.pause") }).click();
  await expect(page.getByRole("button", { name: /^Resume \(\d+ new\)$/ })).toBeVisible({ timeout: 10_000 });
  const held = await rows.count();
  await page.getByRole("button", { name: /^Resume/ }).click();
  await expect.poll(() => rows.count()).toBeGreaterThan(held);

  expect(await seriousViolations(page)).toEqual([]);
});

test("inspects an event's properties, validation and enrichment", async ({ page }) => {
  await page.goto("/explorer?event=purchase");

  const rows = page.getByRole("table").locator("tbody tr");
  await expect(rows.first()).toContainText("purchase");
  await rows.first().click();
  await expect(page.getByText(t("explorerPage.validation.warned"))).toBeVisible();
  await expect(page.getByText(t("explorerPage.schemaVersion", { version: 1 }))).toBeVisible();
  await expect(page.getByRole("tabpanel").getByText("seats")).toBeVisible();

  await page.getByRole("tab", { name: t("explorerPage.enrichment") }).click();
  const enrichment = page.getByRole("tabpanel", { name: t("explorerPage.enrichment") });
  await expect(enrichment.getByText("open-metrics.com/checkout")).toBeVisible();
  await expect(enrichment.getByText("Lyon, FR")).toBeVisible();
  await expect(enrichment.getByText("€49.00")).toBeVisible();

  expect(await seriousViolations(page)).toEqual([]);
});

test("filters by event name through the URL", async ({ page }) => {
  await page.goto("/explorer");
  await page.getByRole("combobox", { name: t("explorerPage.eventName") }).click();
  await page.getByRole("option", { name: "signup", exact: true }).click();

  await expect(page).toHaveURL(/[?&]event=signup/);
  const names = page.getByRole("table").locator("tbody tr td:nth-child(2)");
  await expect(names).toHaveCount(10);
  for (const name of await names.allTextContents()) expect(name).toBe("signup");
});

test("filters by country and property through the URL, and stays filtered while live", async ({ page }) => {
  await page.goto("/explorer");
  await page.getByRole("textbox", { name: t("explorerPage.filters.country") }).fill("fr");
  await page.getByRole("textbox", { name: t("explorerPage.filters.property") }).fill("plan:team");
  await page.getByRole("button", { name: t("explorerPage.filters.apply") }).click();

  await expect(page).toHaveURL(/[?&]country=FR/);
  await expect(page).toHaveURL(/[?&]property=plan(:|%3A)team/);
  const locations = page.getByRole("table").locator("tbody tr td:nth-child(4)");
  await expect(locations.first()).toHaveText("Lyon, FR");
  await expect.poll(() => locations.count()).toBeGreaterThanOrEqual(10);
  for (const location of await locations.allTextContents()) expect(location).toBe("Lyon, FR");

  await page.getByRole("combobox", { name: t("explorerPage.filters.window") }).click();
  await page.getByRole("option", { name: t("explorerPage.filters.window.1h") }).click();
  await expect(page).toHaveURL(/[?&]window=1h/);
  await expect(page.getByText(t("explorerPage.window.1h"))).toBeVisible();

  expect(await seriousViolations(page)).toEqual([]);
});

test("shows the rejected and warned events with their reason", async ({ page }) => {
  await page.goto("/explorer");
  await page.getByRole("tab", { name: t("explorerPage.tabRejected") }).click();

  const rows = page.getByRole("table").locator("tbody tr");
  await expect(rows).toHaveCount(2);
  await expect(rows.first()).toContainText("schema_violation");
  await expect(page.getByText("The property plan has a value that schema version 2 does not allow.")).toBeVisible();
  await expect(page.getByLabel(t("explorerPage.payloadAsSent"))).toContainText('"plan": "enterprise"');

  await page.getByRole("combobox", { name: t("explorerPage.outcome") }).click();
  await page.getByRole("option", { name: t("explorerPage.outcome.warned"), exact: true }).click();
  await expect(rows).toHaveCount(1);
  await expect(rows.first()).toContainText("value_truncated");

  expect(await seriousViolations(page)).toEqual([]);
});

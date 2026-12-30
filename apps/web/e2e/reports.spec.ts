import AxeBuilder from "@axe-core/playwright";
import { expect, type Page, test } from "@playwright/test";
import { t } from "../src/lib/messages";

// Reports → Overview, Acquisition, Engagement and Locations against the mock API, whose breakdown rows (src/mocks/seeds.ts) are
// for the last 30 days and scaled by visitors for other ranges.

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

/** Opens a Reports tab; a click before the page has hydrated does nothing, so click again until the tab is selected. */
async function openTab(page: Page, name: string) {
  const tab = page.getByRole("tab", { name });
  await expect(async () => {
    await tab.click();
    await expect(tab).toHaveAttribute("aria-selected", "true", { timeout: 1_000 });
  }).toPass();
}

test("shows visitors by channel, source and UTM parameter on the Acquisition tab", async ({ page }) => {
  await page.goto("/reports");
  await expect(page.getByText(t("dashboard.range", { dates: "Dec 2 – Dec 31, 2026", timezone: "Europe/Berlin" })))
    .toBeVisible();

  await openTab(page, t("reportsPage.tabAcquisition"));

  const channels = page.getByRole("listitem").filter({ hasText: t("acquisition.channel.organic_search") });
  await expect(channels).toHaveText(`${t("acquisition.channel.organic_search")}34.1%`);
  await expect(page.getByRole("row", { name: /^google\.com/ }).getByRole("cell").nth(1)).toHaveText("2,950 (33.4%)");
  await expect(page.getByRole("rowheader", { name: t("acquisition.direct") })).toBeVisible();
  for (const label of ["acquisition.channels", "acquisition.sources"] as const) {
    await expect(page.getByRole("button", { name: t("glossary.about", { metric: t(label) }) })).toBeVisible();
  }

  const axe = await new AxeBuilder({ page }).include("main").withTags(WCAG_TAGS).analyze();
  expect(axe.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);

  await page.getByRole("tab", { name: t("acquisition.campaign") }).click();
  await expect(page.getByRole("rowheader", { name: "december-launch" })).toBeVisible();
  await expect(page.getByRole("rowheader", { name: t("acquisition.none") })).toBeVisible();
});

test("shows visit metrics and the entry pages, exit pages, time on page and scroll depth on the Engagement tab", async ({ page }) => {
  await page.goto("/reports?range=7d");
  await openTab(page, t("reportsPage.tabEngagement"));

  await expect(page.getByText("2m 34s")).toBeVisible();
  await expect(page.getByRole("row", { name: /^\/docs / }).getByRole("cell")).toHaveText(["922", "29.0%"]);
  for (const label of ["reportsPage.avgDuration", "reportsPage.bounceRate", "reportsPage.pagesPerVisit", "engagement.pages"] as const) {
    await expect(page.getByRole("button", { name: t("glossary.about", { metric: t(label) }) })).toBeVisible();
  }

  const axe = await new AxeBuilder({ page }).include("main").withTags(WCAG_TAGS).analyze();
  expect(axe.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);

  await page.getByRole("tab", { name: t("engagement.timeOnPage") }).click();
  await expect(page.getByRole("row", { name: /^\/about / }).getByRole("cell")).toHaveText(["421", "–", "–"]);
  await expect(page.getByRole("row", { name: /^\/blog / }).getByRole("cell").last()).toHaveText("82.0%");
});

test("shows countries, regions and cities with their precision on the Locations tab", async ({ page }) => {
  await page.goto("/reports");
  await openTab(page, t("reportsPage.tabLocations"));

  await expect(page.getByRole("row", { name: /^United States/ }).getByRole("cell").nth(1)).toHaveText("3,240 (32.4%)");
  await expect(page.getByText(t("locations.precision"))).toBeVisible();
  await expect(page.getByRole("link", { name: t("countries.attribution") })).toBeVisible();
  await expect(page.getByRole("button", { name: t("glossary.about", { metric: t("locations.title") }) })).toBeVisible();

  const axe = await new AxeBuilder({ page }).include("main").withTags(WCAG_TAGS).analyze();
  expect(axe.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);

  await page.getByRole("tab", { name: t("locations.region") }).click();
  await expect(page.getByRole("rowheader", { name: "California, United States" })).toBeVisible();
  await page.getByRole("tab", { name: t("locations.city") }).click();
  // Scoped to the Cities panel: the Regions panel, which also has an Unknown row, can still be leaving.
  const cities = page.getByRole("tabpanel", { name: t("locations.city") });
  await expect(cities.getByRole("rowheader", { name: "London, England, United Kingdom" })).toBeVisible();
  await expect(cities.getByRole("rowheader", { name: t("locations.unknown") })).toBeVisible();
});

test("shows the site's visitors, traffic and channels on the Overview tab, without sample data", async ({ page }) => {
  await page.goto("/reports?range=7d");

  // The dashboard's numbers for the same range (e2e/dashboard.spec.ts).
  const visitors = page
    .getByRole("heading", { name: t("stats.visitors"), exact: true })
    .filter({ visible: true })
    .locator("xpath=../following-sibling::div/p[1]");
  await expect(visitors).toHaveText("201,884");
  for (const metric of ["stats.visits", "stats.pageviews", "stats.bounceRate"] as const) {
    await expect(page.getByRole("heading", { name: t(metric), exact: true }).filter({ visible: true })).toBeVisible();
  }
  await expect(page.getByRole("listitem").filter({ hasText: t("acquisition.channel.organic_search") }).filter({ visible: true }))
    .toBeVisible();
  await expect(page.getByRole("button", { name: t("glossary.about", { metric: t("reportsPage.sources") }) })).toBeVisible();
  await expect(page.getByRole("note")).toHaveCount(0);

  const axe = await new AxeBuilder({ page }).include("main").withTags(WCAG_TAGS).analyze();
  expect(axe.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);
});

test("shows the conversions and conversion rate of each goal on the Conversions tab", async ({ page }) => {
  await page.goto("/reports");
  await openTab(page, t("reportsPage.tabConversions"));

  // The contract's example conversions (contracts/openapi.yaml, StatsConversions).
  const pricing = page.getByRole("listitem").filter({ hasText: "Saw pricing" });
  await expect(pricing).toContainText(t("goals.target.pageview", { path: "/pricing*" }));
  await expect(pricing).toContainText("6,420");
  await expect(pricing).toContainText("13.2%");
  await expect(page.getByRole("listitem").filter({ hasText: "Signup" })).toContainText("2.1%");
  await expect(page.getByRole("button", { name: t("glossary.about", { metric: t("reportsPage.tabConversions") }) }))
    .toBeVisible();

  // The contract's example revenue (StatsRevenue): euros and US dollars.
  await expect(page.getByRole("term").filter({ hasText: t("revenue.net") }).locator("+ dd")).toHaveText("€3,572.85");
  await expect(page.getByRole("table", { name: t("revenue.byCurrency") }).getByRole("row")).toHaveCount(3);
  await expect(page.getByText(t("revenue.notAccounting"))).toBeVisible();

  const axe = await new AxeBuilder({ page }).include("main").withTags(WCAG_TAGS).analyze();
  expect(axe.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);

  await page.getByRole("link", { name: t("common.viewAll") }).click();
  await expect(page).toHaveURL(/\/goals/);
  await expect(page.getByRole("heading", { name: t("goalsPage.title"), level: 1 })).toBeVisible();
});

test("changes the range from the top bar", async ({ page }) => {
  await page.goto("/reports");
  await page.getByRole("button", { name: new RegExp(`^${t("topbar.range")}:`) }).click();
  await page.getByRole("menuitemradio", { name: t("topbar.range.7d") }).click();

  await expect(page).toHaveURL(/\/reports\?range=7d$/);
  await expect(page.getByText(t("dashboard.range", { dates: "Dec 25 – Dec 31, 2026", timezone: "Europe/Berlin" })))
    .toBeVisible();
});

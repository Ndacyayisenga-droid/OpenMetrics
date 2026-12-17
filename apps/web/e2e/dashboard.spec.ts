import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";

// The dashboard against the mock API, whose today is 31 December 2026 in Europe/Berlin and whose totals add up the
// daily series of src/mocks/seeds.ts for the requested range.

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

/** The number on the Visitors card. */
const visitors = (page: Page) =>
  page.getByRole("heading", { name: t("stats.visitors"), exact: true }).locator("xpath=../following-sibling::div/p[1]");

const rangeButton = (page: Page) => page.getByRole("button", { name: new RegExp(`^${t("topbar.range")}:`) });

async function chooseRange(page: Page, label: string) {
  await rangeButton(page).click();
  await page.getByRole("menuitemradio", { name: label }).click();
}

test("shows the last 30 days without a range in the URL", async ({ page }) => {
  await page.goto("/");

  await expect(page.getByText(t("dashboard.range", { dates: "Dec 2 – Dec 31, 2026", timezone: "Europe/Berlin" })))
    .toBeVisible();
  await expect(visitors(page)).toHaveText("484,084");
  await expect(rangeButton(page)).toHaveAccessibleName(`${t("topbar.range")}: ${t("topbar.range.30d")}`);
});

test("puts a chosen preset into the URL and shows its data", async ({ page }) => {
  await page.goto("/");
  await expect(visitors(page)).toHaveText("484,084");

  await chooseRange(page, t("topbar.range.today"));

  await expect(page).toHaveURL(/\?range=today$/);
  await expect(page.getByText(t("dashboard.range", { dates: "Dec 31, 2026", timezone: "Europe/Berlin" })))
    .toBeVisible();
  await expect(visitors(page)).toHaveText("27,500");
});

test("keeps the range when another site is chosen and loads a range from the URL", async ({ page }) => {
  await page.goto("/?range=7d");

  await expect(visitors(page)).toHaveText("201,884");
  await expect(rangeButton(page)).toHaveAccessibleName(`${t("topbar.range")}: ${t("topbar.range.7d")}`);

  await page.getByRole("button", { name: new RegExp(`^${t("topbar.selectSite")}:`) }).click();
  await page.getByRole("menuitemradio", { name: "open-metrics.com" }).click();
  await expect(page).toHaveURL(/range=7d/);
  await expect(page).toHaveURL(/site=0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01/);
  await expect(visitors(page)).toHaveText("201,884");
});

test("applies a custom range from the dialog", async ({ page }) => {
  await page.goto("/");
  await chooseRange(page, t("topbar.range.custom"));
  const dialog = page.getByRole("dialog", { name: t("topbar.custom.title") });
  await expect(dialog).toBeVisible();

  const axe = await new AxeBuilder({ page }).include('[role="dialog"]').withTags(WCAG_TAGS).analyze();
  expect(axe.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);

  await dialog.getByLabel(t("topbar.custom.from")).fill("2026-12-01");
  await dialog.getByLabel(t("topbar.custom.to")).fill("2026-12-07");
  await dialog.getByRole("button", { name: t("topbar.custom.apply") }).click();

  await expect(page).toHaveURL(/\?range=custom&from=2026-12-01&to=2026-12-07$/);
  await expect(page.getByText(t("dashboard.range", { dates: "Dec 1 – Dec 7, 2026", timezone: "Europe/Berlin" })))
    .toBeVisible();
  await expect(visitors(page)).toHaveText("49,100");
});

test("shows visitors now and the browsers and operating systems, and no recent events", async ({ page }) => {
  await page.goto("/");

  await expect(page.getByText(t("visitorsNow.label")).locator("xpath=preceding-sibling::span[1]")).toHaveText("23");
  const browsers = page.locator("section").filter({ has: page.getByText(t("browsers.title"), { exact: true }) });
  await expect(browsers.getByText("Chrome")).toBeVisible();
  await expect(browsers.getByText("51.2%")).toBeVisible();
  await browsers.getByRole("tab", { name: t("browsers.os") }).click();
  await expect(browsers.getByText("Windows")).toBeVisible();
  await expect(page.getByText("Recent Events")).toHaveCount(0);
});

test("links a card's info button to the metric's glossary entry", async ({ page }) => {
  await page.goto("/");

  await page.getByRole("button", { name: t("glossary.about", { metric: t("stats.avgDailyVisitors") }) }).click();
  await page.getByRole("link", { name: t("glossary.average-daily-visitors.term") }).click();

  await expect(page).toHaveURL(/\/glossary#average-daily-visitors$/);
  const entry = page.locator("#average-daily-visitors");
  await expect(entry).toBeInViewport();
  await expect(entry).toContainText(t("glossary.average-daily-visitors.definition"));
});

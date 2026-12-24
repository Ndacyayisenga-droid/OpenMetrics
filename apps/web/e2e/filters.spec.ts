import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";

// Filters against the mock API, which keeps the share of visitors a filter matches in its 30-day breakdown rows
// (src/mocks/seeds.ts): DE has 18.7% of the country rows' visitors.

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

/** The number on the Visitors card. */
const visitors = (page: Page) =>
  page.getByRole("heading", { name: t("stats.visitors"), exact: true }).locator("xpath=../following-sibling::div/p[1]");

const filterBar = (page: Page) => page.getByRole("group", { name: t("filters.title") });

test("filters the dashboard by a clicked country and removes the filter again", async ({ page }) => {
  await page.goto("/?range=30d");
  await expect(visitors(page)).toHaveText("484,084");

  await page.getByRole("button", { name: "Germany", exact: true }).click();

  await expect(page).toHaveURL(/[?&]filter=country(:|%3A)is(:|%3A)DE/);
  await expect(filterBar(page).getByText("Country is Germany")).toBeVisible();
  await expect(visitors(page)).toHaveText("90,524");
  await expect(page.getByRole("button", { name: "United States", exact: true })).toHaveCount(0);
  await expect(page).toHaveURL(/range=30d/);

  const axe = await new AxeBuilder({ page }).include("main").withTags(WCAG_TAGS).analyze();
  expect(axe.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);

  await filterBar(page).getByRole("button", { name: t("filters.remove", { filter: "Country is Germany" }) }).click();

  await expect(page).not.toHaveURL(/filter=/);
  await expect(visitors(page)).toHaveText("484,084");
});

test("adds a filter with the keyboard and keeps it across the Reports tabs", async ({ page }) => {
  await page.goto("/reports");

  await filterBar(page).getByRole("button", { name: t("filters.add") }).focus();
  await page.keyboard.press("Enter");
  await page.getByLabel(t("filters.dimension")).selectOption("source");
  await page.getByLabel(t("filters.operator")).selectOption("is_not");
  await page.getByLabel(t("filters.value")).fill("google.com");

  const axe = await new AxeBuilder({ page }).withTags(WCAG_TAGS).analyze();
  expect(axe.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);

  await page.keyboard.press("Enter");

  await expect(page).toHaveURL(/filter=source(:|%3A)is_not(:|%3A)google\.com/);
  await expect(filterBar(page).getByText("Source is not google.com")).toBeVisible();
  await page.getByRole("tab", { name: t("reportsPage.tabAcquisition") }).click();
  await expect(page.getByRole("rowheader", { name: "google.com" })).toHaveCount(0);
  await expect(page.getByRole("rowheader", { name: "github.com" })).toBeVisible();

  await page.getByRole("tab", { name: t("reportsPage.tabLocations") }).click();
  await page.getByRole("button", { name: "Germany", exact: true }).click();
  await expect(filterBar(page).getByText("Country is Germany")).toBeVisible();
  await expect(filterBar(page).getByText("Source is not google.com")).toBeVisible();

  await filterBar(page).getByRole("button", { name: t("filters.clear") }).click();
  await expect(page).not.toHaveURL(/filter=/);
});

test("ignores filters in the URL that the stats API would refuse", async ({ page }) => {
  await page.goto("/?range=30d&filter=nonsense&filter=device:is:mobile");

  await expect(filterBar(page).getByText("Device is Mobile")).toBeVisible();
  await expect(filterBar(page).getByText(/nonsense/)).toHaveCount(0);
  await expect(visitors(page)).not.toHaveText("484,084");
});

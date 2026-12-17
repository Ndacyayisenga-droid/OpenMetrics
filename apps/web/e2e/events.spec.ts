import AxeBuilder from "@axe-core/playwright";
import { expect, test } from "@playwright/test";
import { t } from "../src/lib/messages";

// The Events page against the mock API, whose today is 31 December 2026 in Europe/Berlin. Its custom events are 3.4%
// of the daily pageviews of src/mocks/seeds.ts, split by name in fixed shares.

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

const metric = (page: import("@playwright/test").Page, label: string) =>
  page.getByText(label, { exact: true }).locator("xpath=following-sibling::p[1]");

test("shows custom events by name for the range in the URL", async ({ page }) => {
  await page.goto("/events");

  await expect(page.getByText(t("dashboard.range", { dates: "Dec 2 – Dec 31, 2026", timezone: "Europe/Berlin" })))
    .toBeVisible();
  await expect(metric(page, t("eventsPage.customEvents"))).toHaveText("23,088");
  await expect(metric(page, t("eventsPage.eventNames"))).toHaveText("5");
  await expect(metric(page, t("eventsPage.topEvent"))).toHaveText("signup");
  await expect(page.getByRole("row", { name: /^signup/ }).getByRole("cell").first()).toHaveText("8,773 (38.0%)");

  for (const label of ["eventsPage.customEvents", "eventsPage.eventNames", "eventsPage.topEvent"] as const) {
    await expect(page.getByRole("button", { name: t("glossary.about", { metric: t(label) }) })).toBeVisible();
  }

  const axe = await new AxeBuilder({ page }).include("main").withTags(WCAG_TAGS).analyze();
  expect(axe.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);
});

test("changes the range from the top bar", async ({ page }) => {
  await page.goto("/events");
  await expect(metric(page, t("eventsPage.customEvents"))).toHaveText("23,088");

  await page.getByRole("button", { name: new RegExp(`^${t("topbar.range")}:`) }).click();
  await page.getByRole("menuitemradio", { name: t("topbar.range.7d") }).click();

  await expect(page).toHaveURL(/\/events\?range=7d$/);
  await expect(metric(page, t("eventsPage.customEvents"))).toHaveText("8,251");
  await expect(page.getByRole("row", { name: /^signup/ }).getByRole("cell").first()).toHaveText("3,135 (38.0%)");
});

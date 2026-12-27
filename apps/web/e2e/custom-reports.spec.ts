import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";

// Reports → Custom against the mock API (API_MOCKING=enabled), which answers with the contract's examples: two saved
// reports, and a preview of visitors and pageviews by country for every definition. The backend's integration tests
// cover the numbers and the allow-lists.

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

async function blockingViolations(page: Page): Promise<string[]> {
  await page.waitForFunction(() =>
    document
      .getAnimations()
      .every((animation) => animation.playState !== "running" || animation.effect?.getTiming().iterations === Infinity),
  );
  const { violations } = await new AxeBuilder({ page }).include("main").withTags(WCAG_TAGS).analyze();
  return violations
    .filter((violation) => violation.impact === "serious" || violation.impact === "critical")
    .map((violation) => `${violation.impact} ${violation.id}: ${violation.help} (${violation.nodes[0]?.target.join(" ")})`);
}

test.beforeEach(async ({ page }) => {
  await page.goto("/reports");
  // A click before the page has hydrated does nothing, so click again until the tab is selected.
  const tab = page.getByRole("tab", { name: t("reportsPage.tabCustom") });
  await expect(async () => {
    await tab.click();
    await expect(tab).toHaveAttribute("aria-selected", "true", { timeout: 1_000 });
  }).toPass();
});

test("previews a new report and lists the saved ones, without serious axe violations", async ({ page }) => {
  const saved = page.getByRole("list", { name: t("customReports.saved") });
  await expect(saved.getByRole("button")).toHaveText([/Daily visits/, /Visitors by country/]);
  const chart = page.getByRole("table", { name: t("customReports.preview") });
  await expect(chart.getByRole("row")).toHaveCount(3);
  await expect(chart.getByRole("row").nth(1)).toContainText("DE");
  expect(await blockingViolations(page), "serious or critical axe violations").toEqual([]);
});

test("changes the report type with the arrow keys", async ({ page }) => {
  await page.getByRole("radio", { name: t("customReports.type.breakdown") }).focus();
  await page.keyboard.press("ArrowLeft");
  await expect(page.getByRole("radio", { name: t("customReports.type.timeseries") })).toBeChecked();
  await expect(page.getByRole("group", { name: t("customReports.field.interval") })).toBeVisible();
  await expect(page.getByRole("checkbox", { name: t("stats.bounceRate") })).toBeVisible();
  await page.keyboard.press("ArrowLeft");
  await expect(page.getByRole("radio", { name: t("customReports.type.totals") })).toBeChecked();
  await expect(page.getByRole("radio", { name: t("customReports.chart.number") })).toBeChecked();
});

test("builds a report and saves it with Enter", async ({ page }) => {
  await page.getByRole("combobox", { name: t("customReports.field.dimension") }).selectOption("country");
  await page.getByRole("radio", { name: t("customReports.chart.table") }).check();
  await page.getByRole("button", { name: t("customReports.filters.add") }).click();
  await page.getByRole("combobox", { name: t("customReports.filters.operator", { number: "1" }) }).selectOption("contains");
  await page.getByRole("textbox", { name: t("customReports.filters.value", { number: "1" }) }).fill("/docs");
  const preview = page.getByRole("main").getByRole("table", { name: t("customReports.preview") });
  await expect(preview.getByRole("columnheader").first()).toHaveText(t("filters.dimension.country"));

  const name = page.getByRole("textbox", { name: t("customReports.field.name") });
  await name.fill("Docs readers by country");
  await name.press("Enter");

  await expect(page.getByRole("main").getByText(t("customReports.savedMessage", { name: "Docs readers by country" }))).toBeVisible();
});

test("opens a saved report, saves a copy and asks before deleting", async ({ page }) => {
  await page.getByRole("list", { name: t("customReports.saved") }).getByRole("button", { name: /Visitors by country/ }).click();
  await expect(page.getByRole("combobox", { name: t("customReports.field.dimension") })).toHaveValue("country");
  await expect(page.getByRole("textbox", { name: t("customReports.filters.value", { number: "1" }) })).toHaveValue("/docs");

  await page.getByRole("button", { name: t("customReports.duplicate") }).click();
  await expect(page.getByRole("main").getByText(t("customReports.duplicated", { name: "Visitors by country (copy)" }))).toBeVisible();

  await page.getByRole("button", { name: t("customReports.delete"), exact: true }).click();
  const dialog = page.getByRole("dialog", { name: t("customReports.deleteTitle") });
  await expect(dialog).toBeVisible();
  await dialog.getByRole("button", { name: t("common.cancel") }).click();
  await expect(dialog).toBeHidden();
});

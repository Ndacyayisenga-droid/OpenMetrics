import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";

// The comparison against the mock API, which adds up the daily series of src/mocks/seeds.ts for the compared dates.

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

const compareButton = (page: Page) => page.getByRole("button", { name: new RegExp(`^${t("compare.label")}:`) });

/** The change badges of the dashboard's cards, by what they compare with. */
const changes = (page: Page, period: string) => page.locator("main").locator(`[title$=" compared to ${period}"]`);

async function chooseComparison(page: Page, name: string) {
  await compareButton(page).click();
  await page.getByRole("menuitemradio", { name }).click();
}

test("compares with the previous period by default, a year earlier on request, and not at all", async ({ page }) => {
  await page.goto("/?range=7d");

  await expect(compareButton(page)).toHaveAccessibleName(`${t("compare.label")}: ${t("compare.short.previous_period")}`);
  await expect(changes(page, t("compare.with.previous_period")).first()).toBeVisible();
  await expect(page.getByRole("listitem").filter({ hasText: t("traffic.previous", { metric: t("traffic.visitors") }) })).toBeVisible();

  await chooseComparison(page, t("compare.previous_year"));

  await expect(page).toHaveURL(/compare=previous_year/);
  await expect(page).toHaveURL(/range=7d/);
  await expect(changes(page, t("compare.with.previous_year")).first()).toBeVisible();

  await chooseComparison(page, t("compare.none"));

  await expect(page).toHaveURL(/compare=none/);
  await expect(page.locator("main").locator('[title*=" compared to "]')).toHaveCount(0);
  await expect(page.getByRole("listitem").filter({ hasText: t("traffic.previous", { metric: t("traffic.visitors") }) })).toHaveCount(0);
});

test("applies a custom comparison with the keyboard, and reads one from the Events page URL", async ({ page }) => {
  await page.goto("/?range=7d");

  await compareButton(page).focus();
  await page.keyboard.press("Enter");
  await page.getByRole("menuitemradio", { name: t("compare.custom") }).focus();
  await page.keyboard.press("Enter");
  const dialog = page.getByRole("dialog", { name: t("compare.custom.title") });
  await expect(dialog).toBeVisible();

  const axe = await new AxeBuilder({ page }).include('[role="dialog"]').withTags(WCAG_TAGS).analyze();
  expect(axe.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);

  await dialog.getByLabel(t("topbar.custom.from")).fill("2026-12-01");
  await dialog.getByLabel(t("topbar.custom.to")).fill("2026-12-07");
  await page.keyboard.press("Enter");

  await expect(page).toHaveURL(/compare=custom&compare_from=2026-12-01&compare_to=2026-12-07/);
  await expect(compareButton(page)).toHaveAccessibleName(`${t("compare.label")}: Dec 1 – Dec 7`);
  await expect(changes(page, "Dec 1 – Dec 7").first()).toBeVisible();

  const main = await new AxeBuilder({ page }).include("main").withTags(WCAG_TAGS).analyze();
  expect(main.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);

  await page.goto("/events?range=7d&compare=custom&compare_from=2026-12-01&compare_to=2026-12-07");

  await expect(compareButton(page)).toHaveAccessibleName(`${t("compare.label")}: Dec 1 – Dec 7`);
  await expect(changes(page, "Dec 1 – Dec 7")).toHaveCount(1);
});

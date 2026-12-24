import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";

// Saved segments against the mock API, which lists the contract's two example segments and accepts every save and
// deletion without keeping it (contracts/openapi.yaml, examples SegmentList and Segment).

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

const filterBar = (page: Page) => page.getByRole("group", { name: t("filters.title") });

const openSegments = (page: Page) => filterBar(page).getByRole("button", { name: t("segments.open", { count: 2 }) }).click();

test("applies a saved segment to the dashboard's filters", async ({ page }) => {
  await page.goto("/?range=30d&filter=browser:is:Firefox");

  await openSegments(page);
  const apply = page.getByRole("button", { name: "German docs readers", exact: true });
  await expect(apply).toHaveAttribute("aria-pressed", "false");

  const axe = await new AxeBuilder({ page }).withTags(WCAG_TAGS).analyze();
  expect(axe.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);

  await apply.click();

  await expect(page).toHaveURL(/filter=country(:|%3A)is(:|%3A)DE/);
  await expect(page).toHaveURL(/filter=page(:|%3A)contains(:|%3A)(\/|%2F)docs/);
  await expect(page).not.toHaveURL(/Firefox/);
  await expect(filterBar(page).getByText("Country is Germany")).toBeVisible();
  await expect(filterBar(page).getByText("Page contains /docs")).toBeVisible();
  await expect(page).toHaveURL(/range=30d/);

  await openSegments(page);
  await expect(page.getByRole("button", { name: "German docs readers", exact: true })).toHaveAttribute(
    "aria-pressed",
    "true",
  );
});

test("saves the current filters as a segment with the keyboard, and deletes one", async ({ page }) => {
  await page.goto("/events?filter=country:is:DE");

  await filterBar(page).getByRole("button", { name: t("segments.open", { count: 2 }) }).focus();
  await page.keyboard.press("Enter");
  await page.getByLabel(t("segments.name")).fill("Germany");
  await page.keyboard.press("Enter");

  await expect(page.getByRole("status").filter({ hasText: t("segments.saved") })).toBeVisible();
  await expect(page.getByLabel(t("segments.name"))).toHaveValue("");

  // Only the segments the user may delete offer it: the second example is not deletable.
  await expect(page.getByRole("button", { name: t("segments.delete", { name: "Search traffic" }) })).toHaveCount(0);
  await page.getByRole("button", { name: t("segments.delete", { name: "German docs readers" }) }).click();

  await expect(page.getByRole("status").filter({ hasText: t("segments.deleted") })).toBeVisible();
});

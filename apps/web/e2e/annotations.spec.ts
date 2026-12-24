import AxeBuilder from "@axe-core/playwright";
import { expect, test } from "@playwright/test";
import { t } from "../src/lib/messages";

// Annotations against the mock API, which lists the contract's two example annotations (Dec 9 and Dec 11, 2026) and
// accepts every addition, change and deletion without keeping it (contracts/openapi.yaml, examples AnnotationList and
// Annotation). The mock's today is Dec 31, 2026, so the last 30 days hold both.

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

test("marks annotated days on the traffic chart and lists them in its data table", async ({ page }) => {
  await page.goto("/?range=30d");

  const table = page.getByRole("table", { name: t("traffic.title") });
  await expect(table.getByRole("columnheader", { name: t("annotations.column") })).toBeAttached();
  await expect(table.getByRole("row", { name: /Dec 9.*Released the new pricing page/ })).toBeAttached();
  await expect(table.getByRole("row", { name: /Dec 11.*Newsletter campaign/ })).toBeAttached();

  // Out of the range: the last 7 days hold neither annotation.
  await page.goto("/?range=7d");
  await expect(
    page.getByRole("table", { name: t("traffic.title") }).getByRole("columnheader", { name: t("annotations.column") }),
  ).toHaveCount(0);
  await expect(page.getByRole("button", { name: t("annotations.title"), exact: true })).toBeVisible();
});

test("adds, changes and deletes annotations with the keyboard", async ({ page }) => {
  await page.goto("/?range=30d");

  await page.getByRole("button", { name: t("annotations.open", { count: 2 }) }).focus();
  await page.keyboard.press("Enter");
  await expect(page.getByLabel(t("annotations.date"))).toHaveValue("2026-12-31");

  const axe = await new AxeBuilder({ page }).withTags(WCAG_TAGS).analyze();
  expect(axe.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);

  await page.getByLabel(t("annotations.text")).fill("Launched the blog");
  await page.keyboard.press("Enter");
  await expect(page.getByRole("status").filter({ hasText: t("annotations.added") })).toBeVisible();
  await expect(page.getByLabel(t("annotations.text"))).toHaveValue("");

  await page.getByRole("button", { name: t("annotations.edit", { text: "Released the new pricing page" }) }).click();
  await page.getByLabel(t("annotations.text")).first().fill("Released the new pricing page (v2)");
  await page.getByRole("button", { name: t("annotations.save") }).click();
  await expect(page.getByRole("status").filter({ hasText: t("annotations.changed") })).toBeVisible();

  // The second example is another member's: only owners and admins may change it.
  await expect(page.getByRole("button", { name: t("annotations.delete", { text: "Newsletter campaign" }) })).toHaveCount(0);
  await page.getByRole("button", { name: t("annotations.delete", { text: "Released the new pricing page" }) }).click();
  await expect(page.getByRole("status").filter({ hasText: t("annotations.deleted") })).toBeVisible();
});

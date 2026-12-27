import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";

// Settings → Audit log against the mock API (API_MOCKING=enabled), which answers with the contract's example: a
// retention change by a user and a finished export. The backend's integration tests cover the filters and paging.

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
  await page.goto("/settings?tab=audit");
  await expect(page.getByRole("tab", { name: t("settingsPage.tabAudit"), selected: true })).toBeVisible();
});

test("shows who did what, and when, without serious axe violations", async ({ page }) => {
  const table = page.getByRole("table", { name: t("auditLog.caption") });
  const rows = table.getByRole("row");
  await expect(rows).toHaveCount(3);
  await expect(rows.nth(1)).toContainText("Ada Lovelace");
  await expect(rows.nth(1)).toContainText(t("auditAction.site.retention_changed"));
  await expect(rows.nth(2)).toContainText(t("auditLog.actorSystem"));
  await expect(rows.nth(2)).toContainText(t("auditAction.export.succeeded"));
  expect(await blockingViolations(page), "serious or critical axe violations").toEqual([]);
});

test("filters by a group of actions with the keyboard", async ({ page }) => {
  const form = page.getByRole("form", { name: t("auditLog.filterLabel") });
  await form.getByLabel(t("auditLog.group")).selectOption("export");
  await form.getByRole("button", { name: t("auditLog.apply") }).focus();
  await page.keyboard.press("Enter");
  // The mock answers every filter with the same example.
  await expect(page.getByRole("status").filter({ hasText: t("auditLog.shown", { count: 2 }) })).toBeAttached();
  await expect(page.getByRole("main").getByRole("alert")).toHaveCount(0);
});

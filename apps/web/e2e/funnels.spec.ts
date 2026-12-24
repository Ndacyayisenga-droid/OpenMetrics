import AxeBuilder from "@axe-core/playwright";
import { expect, test } from "@playwright/test";
import { t } from "../src/lib/messages";

// Funnels against the mock API, which lists the contract's example funnel with its example steps and accepts every
// save and deletion without keeping it (contracts/openapi.yaml, examples FunnelList and StatsFunnel).

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

test("shows the visits at each step of the funnel for the range", async ({ page }) => {
  await page.goto("/funnels");

  await expect(page.getByText(t("dashboard.range", { dates: "Dec 2 – Dec 31, 2026", timezone: "Europe/Berlin" })))
    .toBeVisible();
  await expect(page.getByText("Signup funnel", { exact: true })).toBeVisible();
  const steps = page.getByRole("main").getByRole("listitem");
  await expect(steps).toHaveCount(3);
  await expect(steps.nth(0)).toContainText(t("goals.target.pageview", { path: "/" }));
  await expect(steps.nth(1)).toContainText("5,320 visits · 22.0% of the first step");
  await expect(steps.nth(2)).toContainText("4,408 dropped off (82.9%)");
  await expect(page.getByText(t("funnels.overall", { rate: "3.8%" }))).toBeVisible();
  await expect(page.getByRole("button", { name: t("glossary.about", { metric: t("glossary.funnel-steps.term") }) }))
    .toBeVisible();

  // The range applies; a comparison does not exist for funnels yet.
  await expect(page.getByRole("button", { name: new RegExp(`^${t("topbar.range")}:`) })).toBeVisible();
  await expect(page.getByRole("button", { name: new RegExp(`^${t("compare.label")}:`) })).toHaveCount(0);

  const axe = await new AxeBuilder({ page }).include("main").withTags(WCAG_TAGS).analyze();
  expect(axe.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);
});

test("builds a funnel with the keyboard", async ({ page }) => {
  await page.goto("/funnels");

  await page.getByRole("button", { name: t("funnels.new") }).focus();
  await page.keyboard.press("Enter");
  const dialog = page.getByRole("dialog", { name: t("funnels.dialog.createTitle") });
  await expect(dialog.getByLabel(t("funnels.field.name"))).toBeFocused();

  const axe = await new AxeBuilder({ page }).include('[role="dialog"]').withTags(WCAG_TAGS).analyze();
  expect(axe.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);

  await page.keyboard.type("Docs to pricing");
  await dialog.getByLabel(t("funnels.field.target", { number: "1" })).fill("/docs/*");
  // A step without a target is refused before the funnel is sent.
  await page.keyboard.press("Enter");
  await expect(dialog.getByRole("alert")).toHaveText(t("goals.pathInvalid"));
  await expect(dialog.getByLabel(t("funnels.field.target", { number: "2" }))).toHaveAttribute("aria-invalid", "true");

  await dialog.getByLabel(t("funnels.field.target", { number: "2" })).fill("/pricing");
  await page.keyboard.press("Enter");

  await expect(page.getByRole("status")).toHaveText(t("funnels.saved"));
  await expect(dialog).toHaveCount(0);
});

test("edits and deletes a funnel", async ({ page }) => {
  await page.goto("/funnels");

  await page.getByRole("button", { name: t("funnels.edit", { name: "Signup funnel" }) }).click();
  const edit = page.getByRole("dialog", { name: t("funnels.dialog.editTitle") });
  await expect(edit.getByLabel(t("funnels.field.target", { number: "2" }))).toHaveValue("/pricing*");
  await edit.getByRole("button", { name: t("funnels.save") }).click();
  await expect(page.getByRole("status")).toHaveText(t("funnels.saved"));

  await page.getByRole("button", { name: t("funnels.delete", { name: "Signup funnel" }) }).click();
  const confirm = page.getByRole("dialog", { name: t("funnels.confirmDeleteTitle", { name: "Signup funnel" }) });
  await confirm.getByRole("button", { name: t("funnels.confirmDelete") }).click();
  await expect(page.getByRole("status")).toHaveText(t("funnels.deleted"));
});

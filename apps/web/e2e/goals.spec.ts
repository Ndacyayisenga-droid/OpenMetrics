import AxeBuilder from "@axe-core/playwright";
import { expect, test } from "@playwright/test";
import { t } from "../src/lib/messages";

// Goals against the mock API, which lists the contract's two example goals with their example conversions and
// accepts every save and deletion without keeping it (contracts/openapi.yaml, examples GoalList and StatsConversions).

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

test("lists the goals with their conversions and conversion rate for the range", async ({ page }) => {
  await page.goto("/goals");

  await expect(page.getByText(t("dashboard.range", { dates: "Dec 2 – Dec 31, 2026", timezone: "Europe/Berlin" })))
    .toBeVisible();
  const pricing = page.getByRole("row", { name: /Saw pricing/ });
  await expect(pricing).toContainText(t("goals.target.pageview", { path: "/pricing*" }));
  await expect(pricing).toContainText("6,420");
  await expect(pricing).toContainText("13.2%");
  await expect(page.getByRole("row", { name: /Signup/ })).toContainText(t("goals.target.event", { name: "signup" }));
  await expect(page.getByRole("note")).toHaveCount(0);

  // The range applies; a comparison does not exist for goals yet.
  await expect(page.getByRole("button", { name: new RegExp(`^${t("topbar.range")}:`) })).toBeVisible();
  await expect(page.getByRole("button", { name: new RegExp(`^${t("compare.label")}:`) })).toHaveCount(0);

  const axe = await new AxeBuilder({ page }).include("main").withTags(WCAG_TAGS).analyze();
  expect(axe.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);
});

test("creates a goal with the keyboard", async ({ page }) => {
  await page.goto("/goals");

  await page.getByRole("button", { name: t("goalsPage.newGoal") }).focus();
  await page.keyboard.press("Enter");
  const dialog = page.getByRole("dialog", { name: t("goals.dialog.createTitle") });
  await expect(dialog.getByLabel(t("goals.field.name"))).toBeFocused();

  const axe = await new AxeBuilder({ page }).include('[role="dialog"]').withTags(WCAG_TAGS).analyze();
  expect(axe.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);

  // A path without the leading slash is refused before it is sent.
  await page.keyboard.type("Docs readers");
  await dialog.getByLabel(t("goals.field.path")).fill("docs/*");
  await page.keyboard.press("Enter");
  await expect(dialog.getByRole("alert")).toHaveText(t("goals.pathInvalid"));
  await expect(dialog.getByLabel(t("goals.field.path"))).toHaveAttribute("aria-invalid", "true");

  await dialog.getByLabel(t("goals.field.path")).fill("/docs/*");
  await page.keyboard.press("Enter");

  await expect(page.getByRole("status")).toHaveText(t("goals.saved"));
  await expect(dialog).toHaveCount(0);
});

test("edits and deletes a goal", async ({ page }) => {
  await page.goto("/goals");

  await page.getByRole("button", { name: t("goals.edit", { name: "Signup" }) }).click();
  const edit = page.getByRole("dialog", { name: t("goals.dialog.editTitle") });
  await expect(edit.getByLabel(t("goals.field.eventName"))).toHaveValue("signup");
  await edit.getByRole("button", { name: t("goals.save") }).click();
  await expect(page.getByRole("status")).toHaveText(t("goals.saved"));

  await page.getByRole("button", { name: t("goals.delete", { name: "Signup" }) }).click();
  const confirm = page.getByRole("dialog", { name: t("goals.confirmDeleteTitle", { name: "Signup" }) });
  await confirm.getByRole("button", { name: t("goals.confirmDelete") }).click();
  await expect(page.getByRole("status")).toHaveText(t("goals.deleted"));
});

test("shows the conversions of all goals on the dashboard in place of custom events", async ({ page }) => {
  await page.goto("/");

  const card = page.getByRole("heading", { name: t("stats.conversions"), exact: true });
  await expect(card).toBeVisible();
  await expect(card.locator("xpath=../following-sibling::div/p[1]")).toHaveText("7,710");
  await expect(page.getByRole("heading", { name: t("stats.customEvents"), exact: true })).toHaveCount(0);
});

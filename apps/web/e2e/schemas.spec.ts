import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";

// The Event Schemas pages against the mock API: the contract's example schemas (checkout, signup with two versions)
// and environments, and an observed catalogue in which purchase and search have no schema (src/mocks/schemas.ts).

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

async function seriousViolations(page: Page) {
  // Dialogs and menus fade; contrast measured halfway through is wrong.
  await page.waitForFunction(() =>
    document.getAnimations().every((a) => a.playState !== "running" || a.effect?.getTiming().iterations === Infinity),
  );
  const axe = await new AxeBuilder({ page }).withTags(WCAG_TAGS).analyze();
  return axe.violations.filter((v) => v.impact === "serious" || v.impact === "critical");
}

test("creates a schema from an event the site already sends in a few clicks", async ({ page, isMobile }) => {
  await page.goto("/");
  if (isMobile) await page.getByRole("button", { name: t("nav.openMenu") }).click();
  await page.getByRole("navigation", { name: "Primary" }).getByRole("link", { name: t("nav.schemas") }).click();
  await expect(page.getByRole("heading", { name: t("schemas.title"), level: 1 })).toBeVisible();
  await expect(page.getByRole("link", { name: "signup", exact: true })).toBeVisible();
  expect(await seriousViolations(page)).toEqual([]);

  // Click 1: the event sent without a schema.
  await page.getByRole("link", { name: t("schemas.createFromLabel", { name: "purchase" }) }).click();
  await expect(page.getByRole("heading", { name: t("schemas.editor.newTitle"), level: 1 })).toBeVisible();
  await expect(page.getByLabel(t("schemas.editor.eventName"))).toHaveValue("purchase");
  await expect(page.getByText(t("schemas.editor.fromObserved", { count: 4, name: "purchase" }))).toBeVisible();
  const rows = page.getByRole("group");
  await expect(rows).toHaveCount(4);
  await expect(rows.nth(0).getByLabel(t("schemas.editor.path"))).toHaveValue("coupon");
  await expect(rows.nth(0).getByText(/Sent with different types: string, integer/)).toBeVisible();
  await expect(rows.nth(2).getByRole("combobox", { name: t("schemas.editor.type") })).toContainText("decimal");
  expect(await seriousViolations(page)).toEqual([]);

  // Click 2: mark plan required; click 3: save.
  await rows.nth(1).getByRole("switch", { name: t("schemas.editor.required") }).click();
  await page.getByRole("button", { name: t("schemas.editor.save") }).click();
  // The mock answers every creation with the contract's example schema (signup).
  await expect(page).toHaveURL(/\/schemas\/signup(\?|$)/);
  await expect(page.getByText(t("schemas.versionOf", { version: 2, count: 2 }))).toBeVisible();
});

test("shows a schema's versions and asks before deleting it", async ({ page }) => {
  await page.goto("/schemas/signup");
  await expect(page.getByText(t("schemas.versionOf", { version: 2, count: 2 }))).toBeVisible();
  await page.getByRole("link", { name: new RegExp(`^${t("schemas.version", { version: 1 })}`) }).click();
  await expect(page).toHaveURL(/version=1/);
  await expect(page.getByText(t("schemas.versionOf", { version: 1, count: 2 }))).toBeVisible();

  await page.getByRole("button", { name: t("schemas.delete") }).click();
  const dialog = page.getByRole("dialog", { name: t("schemas.deleteTitle", { name: "signup" }) });
  await expect(dialog).toBeVisible();
  expect(await seriousViolations(page)).toEqual([]);
  await dialog.getByRole("button", { name: t("common.cancel") }).click();
  await expect(dialog).toBeHidden();
});

test("sets an environment's validation mode", async ({ page }) => {
  await page.goto("/schemas");
  const staging = page.getByRole("combobox", { name: t("schemas.modeLabel", { environment: "staging" }) });
  await expect(staging).toContainText(t("schemas.mode.enforce"));
  await staging.click();
  await page.getByRole("option", { name: t("schemas.mode.warn") }).click();
  await expect(page.getByText(t("schemas.modeSaved", { environment: "staging", mode: t("schemas.mode.warn") }))).toBeVisible();
});

test("links an event in the Explorer to its schema version", async ({ page }) => {
  await page.goto("/explorer?event=signup");
  await page.getByRole("link", { name: t("explorerPage.schemaVersion", { version: 2 }) }).click();
  await expect(page).toHaveURL(/\/schemas\/signup\?.*version=2/);
  await expect(page.getByText(t("schemas.versionOf", { version: 2, count: 2 }))).toBeVisible();
});

import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";

// Environments against the mock API: its site has production and staging, and staging answers with a small share of
// production's counts. Adding an environment answers with the contract's example, so the list does not change.

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

/** The number on the Visitors card. */
const visitors = (page: Page) =>
  page.getByRole("heading", { name: t("stats.visitors"), exact: true }).locator("xpath=../following-sibling::div/p[1]");

const environmentButton = (page: Page) =>
  page.getByRole("button", { name: new RegExp(`^${t("topbar.environment")}:`) });

test("shows production by default, staging on request, and keeps it on the other pages", async ({ page }) => {
  await page.goto("/");
  await expect(environmentButton(page)).toHaveAccessibleName(`${t("topbar.environment")}: production`);
  await expect(visitors(page)).toHaveText("484,084");

  await environmentButton(page).click();
  await page.getByRole("menuitemradio", { name: "staging" }).click();

  await expect(page).toHaveURL(/environment=staging/);
  await expect(environmentButton(page)).toHaveAccessibleName(`${t("topbar.environment")}: staging`);
  await expect(visitors(page)).toHaveText("968");

  // Below the lg breakpoint the navigation is behind the menu button.
  const menu = page.getByRole("button", { name: t("nav.openMenu") });
  if (await menu.isVisible()) await menu.click();
  await page.getByRole("navigation", { name: t("nav.primary") }).getByRole("link", { name: t("nav.reports") }).click();
  await expect(page).toHaveURL(/\/reports\?.*environment=staging/);
  await expect(environmentButton(page)).toHaveAccessibleName(`${t("topbar.environment")}: staging`);

  await environmentButton(page).click();
  await page.getByRole("menuitemradio", { name: "production" }).click();
  await expect(page).not.toHaveURL(/environment=/);
});

test("shows production for an environment the site does not have", async ({ page }) => {
  await page.goto("/?environment=preview");

  await expect(environmentButton(page)).toHaveAccessibleName(`${t("topbar.environment")}: production`);
  await expect(visitors(page)).toHaveText("484,084");
});

test("lists a key per environment and adds an environment", async ({ page }) => {
  await page.goto("/websites");
  await page.getByRole("main").getByRole("link", { name: t("websitesPage.settings") }).first().click();
  await expect(page.getByText(t("siteSettings.environment", { name: "staging" }))).toBeVisible();
  await expect(page.getByRole("button", { name: t("siteSettings.rotate") })).toHaveCount(2);

  await page.getByRole("button", { name: t("siteSettings.environmentAdd") }).click();
  const dialog = page.getByRole("dialog", { name: t("siteSettings.environmentAddTitle") });
  await expect(dialog).toBeVisible();
  const axe = await new AxeBuilder({ page }).include('[role="dialog"]').withTags(WCAG_TAGS).analyze();
  expect(axe.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);

  await dialog.getByLabel(t("siteSettings.environmentName")).fill("staging");
  await dialog.getByRole("button", { name: t("siteSettings.environmentAddConfirm") }).click();
  await expect(dialog.getByText(t("siteSettings.environmentConflict"))).toBeVisible();

  await dialog.getByLabel(t("siteSettings.environmentName")).fill("development");
  await dialog.getByRole("button", { name: t("siteSettings.environmentAddConfirm") }).click();
  await expect(dialog).toBeHidden();
});

test("asks before deleting an environment other than production", async ({ page }) => {
  await page.goto("/websites");
  await page.getByRole("main").getByRole("link", { name: t("websitesPage.settings") }).first().click();
  await expect(page.getByRole("button", { name: `${t("siteSettings.environmentDelete")}: production` })).toHaveCount(0);

  await page.getByRole("button", { name: `${t("siteSettings.environmentDelete")}: staging` }).click();
  const dialog = page.getByRole("dialog", { name: t("siteSettings.environmentDeleteTitle", { name: "staging" }) });
  await expect(dialog).toBeVisible();
  const axe = await new AxeBuilder({ page }).include('[role="dialog"]').withTags(WCAG_TAGS).analyze();
  expect(axe.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);

  await dialog.getByRole("button", { name: t("siteSettings.environmentDeleteConfirm") }).click();
  await expect(dialog).toBeHidden();
});

test("shows the live activity of the chosen environment", async ({ page }) => {
  await page.goto("/live?environment=staging");
  await expect(page.getByRole("heading", { level: 1, name: t("livePage.title") })).toBeVisible();
  await expect(environmentButton(page)).toHaveAccessibleName(`${t("topbar.environment")}: staging`);

  // Clicked until the page has hydrated and the menu opens.
  await expect(async () => {
    await environmentButton(page).click();
    await expect(page.getByRole("menuitemradio", { name: "production" })).toBeVisible({ timeout: 1_000 });
  }).toPass();
  await page.getByRole("menuitemradio", { name: "production" }).click();
  await expect(page).not.toHaveURL(/environment=/);
  await expect(environmentButton(page)).toHaveAccessibleName(`${t("topbar.environment")}: production`);
});

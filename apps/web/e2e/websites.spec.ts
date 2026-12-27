import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";

// The Websites page's dialogs against the mock API (API_MOCKING=enabled): it answers with the contract's
// examples, so a created site is not listed afterwards; tests against the backend cover persistence.

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

async function blockingViolations(page: Page, scope = '[role="dialog"]'): Promise<string[]> {
  // Dialogs fade in; colour contrast measured halfway through is wrong (as in journeys/support.ts).
  await page.waitForFunction(() =>
    document
      .getAnimations()
      .every((animation) => animation.playState !== "running" || animation.effect?.getTiming().iterations === Infinity),
  );
  const { violations } = await new AxeBuilder({ page }).include(scope).withTags(WCAG_TAGS).analyze();
  return violations
    .filter((violation) => violation.impact === "serious" || violation.impact === "critical")
    .map((violation) => `${violation.impact} ${violation.id}: ${violation.help} (${violation.nodes[0]?.target.join(" ")})`);
}

test.beforeEach(async ({ page }) => {
  await page.goto("/websites");
  await expect(page.getByRole("heading", { level: 1 })).toHaveText(t("websitesPage.title"));
});

test("adds a website and selects it", async ({ page }) => {
  await page.getByRole("button", { name: t("websitesPage.add") }).first().click();
  const dialog = page.getByRole("dialog", { name: t("websitesPage.dialogTitle") });
  await expect(dialog).toBeVisible();
  expect(await blockingViolations(page), "serious or critical axe violations").toEqual([]);

  await dialog.getByLabel(t("websitesPage.domainLabel")).fill("not a domain");
  await dialog.getByRole("button", { name: t("websitesPage.add") }).click();
  await expect(dialog.getByText(t("websitesPage.domainInvalid"))).toBeVisible();

  await dialog.getByLabel(t("websitesPage.domainLabel")).fill("https://shop.example.com/");
  await dialog.getByRole("button", { name: t("websitesPage.add") }).click();

  await expect(dialog).toBeHidden();
  await expect(page).toHaveURL(/\/websites\?site=[0-9a-f-]{36}$/);
});

test("asks before removing a website", async ({ page }) => {
  await page.getByRole("button", { name: t("websitesPage.moreFor", { domain: "open-metrics.com" }) }).click();
  await page.getByRole("menuitem", { name: t("websitesPage.remove") }).click();
  const dialog = page.getByRole("dialog", { name: t("websitesPage.removeTitle", { domain: "open-metrics.com" }) });
  await expect(dialog).toBeVisible();
  expect(await blockingViolations(page), "serious or critical axe violations").toEqual([]);

  await dialog.getByRole("button", { name: t("common.cancel") }).click();
  await expect(dialog).toBeHidden();
});

test("keeps the selected site when navigating", async ({ page }) => {
  await page.getByRole("link", { name: t("websitesPage.viewAnalytics") }).click();
  await expect(page).toHaveURL(/\/\?site=[0-9a-f-]{36}$/);
  const site = new URL(page.url()).searchParams.get("site");

  // Below the lg breakpoint the navigation is behind the menu button.
  const menu = page.getByRole("button", { name: t("nav.openMenu") });
  if (await menu.isVisible()) await menu.click();
  await page.getByRole("navigation", { name: t("nav.primary") }).getByRole("link", { name: t("nav.events") }).click();
  await expect(page).toHaveURL(new RegExp(`/events\\?site=${site}$`));
});

test("opens a website's settings and asks before rotating its key", async ({ page }) => {
  await page.getByRole("main").getByRole("link", { name: t("websitesPage.settings") }).first().click();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText(t("siteSettings.title", { name: "Open Metrics" }));
  await expect(page).toHaveURL(/\/websites\/[0-9a-f-]{36}\/settings\?site=[0-9a-f-]{36}$/);
  await expect(page.getByLabel(t("siteSettings.personalDataGuard"))).toHaveValue("warn");

  await page.getByRole("button", { name: t("siteSettings.rotate") }).first().click();
  const dialog = page.getByRole("dialog", { name: t("siteSettings.rotateTitle") });
  await expect(dialog).toBeVisible();
  expect(await blockingViolations(page), "serious or critical axe violations").toEqual([]);
  await dialog.getByRole("button", { name: t("common.cancel") }).click();
  await expect(dialog).toBeHidden();
  expect(await blockingViolations(page, "main"), "serious or critical axe violations on the settings").toEqual([]);

  await page.getByRole("link", { name: t("siteSettings.back") }).click();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText(t("websitesPage.title"));
});

test("links from a website's settings to its privacy settings", async ({ page }) => {
  await page.getByRole("main").getByRole("link", { name: t("websitesPage.settings") }).first().click();
  await page.getByRole("link", { name: t("privacySettings.manage") }).click();
  await expect(page).toHaveURL(/\/settings\?site=[0-9a-f-]{36}&tab=privacy$/);
  await expect(page.getByRole("tab", { name: t("settingsPage.tabPrivacy"), selected: true })).toBeVisible();
  await expect(page.getByText(t("privacySettings.site", { name: "Open Metrics" }))).toBeVisible();
});

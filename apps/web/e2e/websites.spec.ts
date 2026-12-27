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

test("shows whether a website honours Do-Not-Track and saves the switch", async ({ page }) => {
  // The mock API answers both the read and the change with the contract's example, which honours Do-Not-Track.
  await page.getByRole("main").getByRole("link", { name: t("websitesPage.settings") }).first().click();
  const toggle = page.getByRole("switch", { name: t("dnt.label") });
  await expect(toggle).toBeChecked();
  await toggle.click();
  await expect(page.getByText(t("dnt.on"))).toBeVisible();
  expect(await blockingViolations(page, "main"), "serious or critical axe violations on the settings").toEqual([]);
});

test("shows a website's location precision and saves a choice", async ({ page }) => {
  // The mock API answers both the read and the change with the contract's example, which stores the country only.
  await page.getByRole("main").getByRole("link", { name: t("websitesPage.settings") }).first().click();
  const group = page.getByRole("group", { name: t("locationPrecision.title") });
  await expect(group.getByRole("radio", { name: new RegExp(`^${t("locationPrecision.country")}`) })).toBeChecked();
  // A click, not check(): the mock stores nothing, so the answer keeps "country" selected.
  await group.getByRole("radio", { name: new RegExp(`^${t("locationPrecision.region")}`) }).click();
  await expect(group.getByRole("status")).toHaveText(t("locationPrecision.saved"));
});

test("shows a website's exclusions and saves a changed list", async ({ page }) => {
  // The mock API answers with the contract's example: /admin/** and /preview/*, an IPv4 and an IPv6 range.
  await page.getByRole("main").getByRole("link", { name: t("websitesPage.settings") }).first().click();
  const pages = page.getByLabel(t("exclusions.paths"));
  await expect(pages).toHaveValue("/admin/**\n/preview/*");
  await expect(page.getByLabel(t("exclusions.ranges"))).toHaveValue("203.0.113.0/24\n2001:db8:1234::/48");

  const card = page.locator("form").filter({ has: pages });
  await pages.fill("/admin/**\nstaging");
  await card.getByRole("button", { name: t("exclusions.save") }).click();
  await expect(card.getByText(t("exclusions.invalidPaths", { lines: "2" }))).toBeVisible();
  await expect(pages).toHaveAttribute("aria-invalid", "true");

  await pages.fill("/admin/**\n/staging/**");
  await card.getByRole("button", { name: t("exclusions.save") }).click();
  await expect(card.getByRole("status")).toHaveText(t("exclusions.saved"));
  expect(await blockingViolations(page, "main"), "serious or critical axe violations on the settings").toEqual([]);
});

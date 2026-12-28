import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { translate } from "../src/lib/messages";

// The dashboard in German: chosen by the om_locale cookie, by the browser's Accept-Language, or in
// Settings → General. The address stays the same in every language.

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];
const de = (key: Parameters<typeof translate>[1], params?: Record<string, string | number>) => translate("de", key, params);
const en = (key: Parameters<typeof translate>[1]) => translate("en", key);

async function blockingViolations(page: Page): Promise<string[]> {
  await page.waitForFunction(() =>
    document
      .getAnimations()
      .every((animation) => animation.playState !== "running" || animation.effect?.getTiming().iterations === Infinity),
  );
  const { violations } = await new AxeBuilder({ page }).withTags(WCAG_TAGS).analyze();
  return violations
    .filter((violation) => violation.impact === "serious" || violation.impact === "critical")
    .map((violation) => `${violation.impact} ${violation.id}: ${violation.help} (${violation.nodes[0]?.target.join(" ")})`);
}

/** The primary navigation in German; below the lg breakpoint it is behind the menu button, opened once hydrated. */
async function germanNavigation(page: Page) {
  await expect(page.locator("html")).toHaveAttribute("lang", "de");
  const nav = page.getByRole("navigation", { name: de("nav.primary") });
  const settings = nav.getByRole("link", { name: de("nav.settings") });
  const menu = page.getByRole("button", { name: de("nav.openMenu") });
  await expect(async () => {
    if (!(await settings.isVisible()) && (await menu.isVisible())) await menu.click();
    await expect(settings).toBeVisible({ timeout: 1000 });
  }).toPass();
  return nav;
}

test.describe("with the German cookie", () => {
  test.beforeEach(async ({ context, baseURL }) => {
    await context.addCookies([{ name: "om_locale", value: "de", url: baseURL! }]);
  });

  test("shows the dashboard in German at the same address, without serious axe violations", async ({ page }) => {
    await page.goto("/");
    await expect(page).toHaveURL(/\/$/);
    await expect(page.locator("html")).toHaveAttribute("lang", "de");
    expect(await blockingViolations(page), "serious or critical axe violations").toEqual([]);
    const nav = await germanNavigation(page);
    await expect(nav.getByRole("link", { name: de("nav.settings") })).toBeVisible();
    await expect(nav.getByRole("link", { name: de("nav.billing") })).toBeVisible();
  });

  test("keeps German after a client-side navigation", async ({ page }) => {
    await page.goto("/");
    await (await germanNavigation(page)).getByRole("link", { name: de("nav.settings") }).click();
    await expect(page).toHaveURL(/\/settings/);
    await expect(page.getByRole("button", { name: de("language.save") })).toBeVisible();
    await expect(page.locator("html")).toHaveAttribute("lang", "de");
  });

  test("shows an unknown address as not found in German", async ({ page }) => {
    const response = await page.goto("/no-such-page");
    expect(response?.status()).toBe(404);
    await expect(page.locator("html")).toHaveAttribute("lang", "de");
    await expect(page.getByRole("heading", { level: 1, name: de("notFound.title") })).toBeVisible();
    await expect(page.getByRole("link", { name: de("common.backToDashboard") })).toBeVisible();
  });
});

test.describe("without a cookie", () => {
  test.use({ locale: "de-DE", extraHTTPHeaders: { "Accept-Language": "de-DE,de;q=0.9" } });

  test("follows the browser's language", async ({ page }) => {
    await page.goto("/");
    await expect((await germanNavigation(page)).getByRole("link", { name: de("nav.billing") })).toBeVisible();
  });
});

test("switches the language in Settings → General and keeps it", async ({ page }) => {
  await page.goto("/settings");
  await expect(page.locator("html")).toHaveAttribute("lang", "en");
  const select = page.getByLabel(en("language.label"));
  await select.selectOption("de");
  await page.getByRole("button", { name: en("language.save") }).click();
  await expect(page.locator("html")).toHaveAttribute("lang", "de");
  await expect(page.getByRole("button", { name: de("language.save") })).toBeVisible();
  await page.goto("/");
  await expect(page.locator("html")).toHaveAttribute("lang", "de");
});

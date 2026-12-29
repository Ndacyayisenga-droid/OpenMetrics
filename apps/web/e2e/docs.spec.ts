import latest from "@openmetrics/tracker/releases/latest.json";
import { expect, type Page, test } from "@playwright/test";
import { t } from "../src/lib/messages";

// The documentation is the documentation site (docs-site/, https://docs.open-metrics.com). The app links to it, sends
// its former /docs pages there, and keeps what depends on this deployment: the snippets with this release's files.

const SITE = "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01";

/** Opens a snippet tab; a click before the page has hydrated does nothing, so click again until the tab is selected. */
async function openSnippetTab(page: Page, name: string) {
  const tab = page.getByRole("tab", { name });
  await expect(async () => {
    await tab.click();
    await expect(tab).toHaveAttribute("aria-selected", "true", { timeout: 1_000 });
  }).toPass();
}

test.describe("without signing in", () => {
  // Fixture sign-in counts everyone as signed in until this cookie is set (src/lib/auth/mode.ts).
  test.beforeEach(async ({ context, baseURL }) => {
    await context.addCookies([{ name: "om_fixtures_signed_out", value: "1", url: baseURL! }]);
  });

  test("sends the former documentation pages to the documentation site", async ({ request }) => {
    for (const [path, location] of [
      [`/docs?site=${SITE}`, `https://docs.open-metrics.com/?site=${SITE}`],
      ["/docs/installation", "https://docs.open-metrics.com/integrate/website/"],
      ["/docs/proxy", "https://docs.open-metrics.com/integrate/proxy/"],
      ["/docs/stats-api", "https://docs.open-metrics.com/developers/stats-api/"],
      ["/docs/privacy", "https://docs.open-metrics.com/privacy/"],
      ["/docs/guarantees", "https://docs.open-metrics.com/data/guarantees/"],
      ["/docs/support", "https://docs.open-metrics.com/support/"],
      ["/docs/anything-else", "https://docs.open-metrics.com/"],
      ["/docs/glossary", "/glossary"],
    ] as const) {
      const response = await request.get(path, { maxRedirects: 0 });
      expect(response.status(), path).toBe(308);
      expect(response.headers().location, path).toBe(location);
    }
  });

  test("still protects the app", async ({ page }) => {
    await page.goto("/websites");

    await expect(page).toHaveURL(/\/login\?callbackUrl=%2Fwebsites$/);
  });
});

test("shows the debug build's and the proxy's snippets with this release's files", async ({ page }) => {
  await page.goto(`/developers?site=${SITE}`);

  await openSnippetTab(page, t("devPage.snippetDebug"));
  const debug = page.getByLabel(`${t("devPage.snippetLabel")}: ${t("devPage.snippetDebug")}`);
  await expect(debug).toContainText(`/s/${latest.debug.file}`);
  await expect(debug).toContainText(latest.debug.integrity);
  expect((await page.request.get(`/s/${latest.debug.file}`)).status()).toBe(200);

  await openSnippetTab(page, t("devPage.snippetProxy"));
  const proxy = page.getByLabel(`${t("devPage.snippetLabel")}: ${t("devPage.snippetProxy")}`);
  await expect(proxy).toContainText(`src="/m/s/${latest.file}"`);
  await expect(proxy).toContainText('data-api="/m"');
});

test("the sidebar leads to the documentation site in a new tab", async ({ page }) => {
  await page.goto("/websites");
  const link = page.getByRole("link", { name: new RegExp(`^${t("nav.documentation")}`) });
  // Below the lg breakpoint the navigation is behind the menu button, which does nothing until the page has hydrated.
  const menu = page.getByRole("button", { name: t("nav.openMenu") });
  if (page.viewportSize()!.width < 1024) {
    await expect(async () => {
      if (!(await link.isVisible())) await menu.click();
      await expect(link).toBeVisible({ timeout: 1_000 });
    }).toPass();
  }

  await expect(link).toHaveAttribute("href", "https://docs.open-metrics.com/");
  await expect(link).toHaveAttribute("target", "_blank");
});

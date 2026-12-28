import latest from "@openmetrics/tracker/releases/latest.json";
import { expect, test } from "@playwright/test";
import { t } from "../src/lib/messages";

// The public documentation (issue #83): readable without an account, and linked from the places in the product
// where its questions come up. pages.spec.ts checks each page for errors and accessibility.

const SITE = "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01";

test.describe("without signing in", () => {
  // Fixture sign-in counts everyone as signed in until this cookie is set (src/lib/auth/mode.ts).
  test.beforeEach(async ({ context, baseURL }) => {
    await context.addCookies([{ name: "om_fixtures_signed_out", value: "1", url: baseURL! }]);
  });

  test("shows every documentation page instead of the sign-in page", async ({ page }) => {
    await page.goto("/docs");
    await expect(page).toHaveURL(/\/docs$/);
    await expect(page.getByRole("heading", { level: 1 })).toHaveText(t("docs.title"));

    const nav = page.getByRole("navigation", { name: t("docs.nav") });
    for (const [title, path] of [
      ["docs.installation.title", "/docs/installation"],
      ["docs.glossary.title", "/docs/glossary"],
      ["docs.privacy.title", "/docs/privacy"],
      ["docs.guarantees.title", "/docs/guarantees"],
      ["docs.proxy.title", "/docs/proxy"],
      ["docs.statsApi.title", "/docs/stats-api"],
      ["docs.support.title", "/docs/support"],
    ] as const) {
      await nav.getByRole("link", { name: t(title) }).click();
      await expect(page).toHaveURL(new RegExp(`${path}$`));
      await expect(page.getByRole("heading", { level: 1 })).toHaveText(t(title));
      await expect(nav.getByRole("link", { name: t(title) })).toHaveAttribute("aria-current", "page");
    }
  });

  test("shows the installation snippet with a placeholder key", async ({ page }) => {
    await page.goto("/docs/installation");

    await expect(page.getByRole("main")).toContainText("om_pk_YOUR_KEY");
  });

  test("shows how to install the npm packages", async ({ page }) => {
    await page.goto("/docs/installation#npm");

    // The second set of tabs; the first is the snippet's.
    const packages = page.getByRole("tablist").nth(1);
    await expect(packages.getByRole("tab")).toHaveText(["Next.js", "React", "Vue", "JavaScript"]);
    await expect(page.getByLabel("npm packages: Next.js")).toContainText('<OpenMetrics trackingKey="om_pk_YOUR_KEY"');
    await packages.getByRole("tab", { name: "React" }).click();
    await expect(page.getByLabel("npm packages: React")).toContainText("npm install @openmetrics/react");
    await packages.getByRole("tab", { name: "Vue" }).click();
    await expect(page.getByLabel("npm packages: Vue")).toContainText('.use(OpenMetrics, { trackingKey: "om_pk_YOUR_KEY"');
  });

  test("shows how to send events from a Node.js server", async ({ page }) => {
    await page.goto("/docs/installation#server");

    const snippet = page.getByLabel("Node.js server");
    await expect(snippet).toContainText("npm install @openmetrics/node");
    await expect(snippet).toContainText('trackingKey: "om_pk_YOUR_KEY"');
    await expect(snippet).toContainText("apiKey: process.env.OPENMETRICS_API_KEY");
    await expect(page.getByRole("link", { name: "API & SDKs" }).first()).toHaveAttribute("href", "/developers");
  });

  test("shows the debug build's snippet, which the web app serves", async ({ page }) => {
    await page.goto("/docs/installation#debug");

    const snippet = page.getByLabel("Debug build snippet");
    await expect(snippet).toContainText(`/s/${latest.debug.file}`);
    await expect(snippet).toContainText(latest.debug.integrity);
    const script = await page.request.get(`/s/${latest.debug.file}`);
    expect(script.status()).toBe(200);
  });

  test("shows the first-party proxy setups with this deployment's addresses", async ({ page }) => {
    await page.goto("/docs/proxy");

    const snippet = page.getByLabel("Snippet through your domain");
    await expect(snippet).toContainText(`src="/m/s/${latest.file}"`);
    await expect(snippet).toContainText('data-api="/m"');
    await expect(page.getByLabel("Route handler")).toContainText("X-OM-Proxy-Key");
    await expect(page.getByLabel("Nginx")).toContainText("proxy_set_header X-OM-Client-IP $remote_addr;");
    await expect(page.getByLabel("Cloudflare Worker")).toContainText("CF-Connecting-IP");
    const script = await page.request.get(`/s/${latest.file}`);
    expect(script.status()).toBe(200);
  });

  test("shows the Stats API request with this deployment's address", async ({ page }) => {
    await page.goto("/docs/stats-api");

    await expect(page.getByLabel(t("docs.statsApi.request"))).toContainText("/api/v1/sites/SITE_ID/stats/aggregate?range=30d");
    await expect(page.getByLabel(t("docs.statsApi.request"))).toContainText("Authorization: Bearer $OPEN_METRICS_API_KEY");
  });

  test("still protects the app", async ({ page }) => {
    await page.goto("/websites");

    await expect(page).toHaveURL(/\/login\?callbackUrl=%2Fwebsites$/);
  });
});

test("the sidebar leads to the documentation", async ({ page }) => {
  await page.goto("/websites");
  const link = page.getByRole("link", { name: t("nav.documentation") });
  // Below the lg breakpoint the navigation is behind the menu button, which does nothing until the page has hydrated.
  const menu = page.getByRole("button", { name: t("nav.openMenu") });
  if (page.viewportSize()!.width < 1024) {
    await expect(async () => {
      if (!(await link.isVisible())) await menu.click();
      await expect(link).toBeVisible({ timeout: 1_000 });
    }).toPass();
  }
  await link.click();

  await expect(page).toHaveURL(/\/docs$/);
  await expect(page.getByRole("heading", { level: 1 })).toHaveText(t("docs.title"));
});

test("onboarding links to the installation guide", async ({ page }) => {
  await page.goto(`/onboarding?site=${SITE}`);
  await page.getByRole("link", { name: t("onboarding.installGuide") }).click();

  await expect(page.getByRole("heading", { level: 1 })).toHaveText(t("docs.installation.title"));
});

test("a website's privacy settings link to the privacy page", async ({ page }) => {
  await page.goto(`/websites/${SITE}/settings`);
  await page.getByRole("link", { name: t("siteSettings.privacyDocs") }).click();

  await expect(page.getByRole("heading", { level: 1 })).toHaveText(t("docs.privacy.title"));
});

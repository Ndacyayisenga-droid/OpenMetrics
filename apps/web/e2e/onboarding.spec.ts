import { createHash } from "node:crypto";
import latest from "@openmetrics/tracker/releases/latest.json";
import AxeBuilder from "@axe-core/playwright";
import { expect, test } from "@playwright/test";
import { t } from "../src/lib/messages";

// Onboarding against the mock API (API_MOCKING=enabled): creating a site answers with the seed site, whose
// events already arrive, so the flow runs through to the dashboard link. Waiting and checking again are covered
// by src/components/onboarding/InstallationCheck.test.tsx.

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

test("adds a website, shows its snippet and its first event, and links to its dashboard", async ({ page }) => {
  await page.goto("/onboarding");
  await expect(page.getByRole("heading", { level: 1 })).toHaveText(t("onboarding.title"));

  await page.getByLabel(t("websitesPage.domainLabel")).fill("shop.example.com");
  await page.getByRole("button", { name: t("websitesPage.add") }).click();

  await expect(page).toHaveURL(/\/onboarding\?site=[0-9a-f-]{36}$/);
  const html = page.getByLabel(`${t("devPage.snippetLabel")}: HTML`);
  await expect(html).toContainText('data-key="om_pk_');
  await expect(html).toContainText(`/s/${latest.file}"`);
  await expect(html).toContainText(`integrity="${latest.integrity}"`);
  // The installation check's status; the snippet's copy button has its own.
  const status = page.getByRole("status").filter({ hasText: /First event received on/ });
  await expect(status).toBeVisible();
  // Next.js streams the document title after the navigation; axe's document-title rule must not run before it.
  await expect(page).toHaveTitle(new RegExp(t("onboarding.title")));
  const { violations } = await new AxeBuilder({ page }).withTags(WCAG_TAGS).analyze();
  expect(violations.filter((v) => v.impact === "serious" || v.impact === "critical").map((v) => v.id)).toEqual([]);

  const site = new URL(page.url()).searchParams.get("site");
  await status.getByRole("link", { name: t("onboarding.toDashboard") }).click();
  await expect(page).toHaveURL(new RegExp(`/\\?site=${site}$`));
});

// Each framework's guide, as a visitor reaches it from the picker: the link keeps the site, marks the current
// framework and shows its code with the site's key.
const SITE = "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01";
const GUIDES = [
  { framework: "html", label: "HTML", code: "HTML", text: "Paste the script into the <head>" },
  { framework: "react", label: "React", code: "React", text: "Render <Analytics /> once" },
  { framework: "next", label: "Next.js", code: "Next.js", text: "Put the script in your root layout" },
  { framework: "vue", label: "Vue", code: "Vue", text: "Add these lines to main.ts" },
  { framework: "cms", label: "WordPress or another CMS", code: "WordPress", text: "WordPress: add this" },
  { framework: "server", label: "Server SDK", code: "Node.js", text: "Create a secret API key" },
];

for (const guide of GUIDES) {
  test(`guides the ${guide.label} installation with the site's key`, async ({ page }) => {
    // Start from another framework, so the picker's link is what opens this guide.
    await page.goto(`/onboarding?site=${SITE}&framework=${guide.framework === "html" ? "server" : "html"}`);
    const picker = page.getByRole("navigation", { name: t("onboarding.frameworkLabel") });
    await picker.getByRole("link", { name: guide.label, exact: true }).click();

    await expect(page).toHaveURL(new RegExp(`framework=${guide.framework}$`));
    await expect(picker.getByRole("link", { name: guide.label, exact: true })).toHaveAttribute("aria-current", "true");
    const steps = page.getByRole("list", { name: t("onboarding.guideLabel", { framework: guide.label }) });
    await expect(steps.getByText(guide.text, { exact: false })).toBeVisible();
    await expect(steps.getByLabel(`${t("devPage.snippetLabel")}: ${guide.code}`, { exact: true })).toContainText("om_pk_");
    await expect(page).toHaveTitle(new RegExp(t("onboarding.title")));
    const { violations } = await new AxeBuilder({ page }).withTags(WCAG_TAGS).analyze();
    expect(violations.filter((v) => v.impact === "serious" || v.impact === "critical").map((v) => v.id)).toEqual([]);
  });
}

test("serves the tracking script to websites without a sign-in", async ({ page, baseURL }) => {
  await page.context().addCookies([{ name: "om_fixtures_signed_out", value: "1", url: baseURL! }]);

  const script = await page.request.get("/om.js", { maxRedirects: 0 });
  expect(script.status()).toBe(200);
  expect(script.headers()["content-type"]).toContain("javascript");
  expect(await script.text()).toContain("dataset");

  // The release the snippets pin: cached for a year, loadable across origins with its integrity hash.
  const release = await page.request.get(`/s/${latest.file}`, { maxRedirects: 0 });
  expect(release.status()).toBe(200);
  expect(release.headers()["content-type"]).toContain("javascript");
  expect(release.headers()["cache-control"]).toBe("public, max-age=31536000, immutable");
  expect(release.headers()["access-control-allow-origin"]).toBe("*");
  expect(`sha384-${createHash("sha384").update(await release.body()).digest("base64")}`).toBe(latest.integrity);
  expect((await page.request.get("/s/om.0000000000000000.js", { maxRedirects: 0 })).status()).toBe(404);

  // Its debug build (T9), the same way.
  const debug = await page.request.get(`/s/${latest.debug.file}`, { maxRedirects: 0 });
  expect(debug.status()).toBe(200);
  expect(debug.headers()["cache-control"]).toBe("public, max-age=31536000, immutable");
  expect(debug.headers()["access-control-allow-origin"]).toBe("*");
  expect(`sha384-${createHash("sha384").update(await debug.body()).digest("base64")}`).toBe(latest.debug.integrity);
  expect(await debug.text()).toContain("Open Metrics: debug build");
  expect((await page.request.get("/s/om.debug.0000000000000000.js", { maxRedirects: 0 })).status()).toBe(404);

  // Pages still need a sign-in.
  expect((await page.request.get("/developers", { maxRedirects: 0 })).status()).toBe(307);
});

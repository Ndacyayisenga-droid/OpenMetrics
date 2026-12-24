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
  await expect(page.getByLabel(`${t("devPage.snippetLabel")}: HTML`)).toContainText('data-key="om_pk_');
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

test("serves the tracking script to websites without a sign-in", async ({ page, baseURL }) => {
  await page.context().addCookies([{ name: "om_fixtures_signed_out", value: "1", url: baseURL! }]);

  const script = await page.request.get("/om.js", { maxRedirects: 0 });
  expect(script.status()).toBe(200);
  expect(script.headers()["content-type"]).toContain("javascript");
  expect(await script.text()).toContain("dataset");

  // Pages still need a sign-in.
  expect((await page.request.get("/developers", { maxRedirects: 0 })).status()).toBe(307);
});

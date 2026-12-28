import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";

/** The WCAG 2.2 A and AA rules of axe-core. */
const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

const escapeRegExp = (value: string) => value.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");

/** The dashboard greets the signed-in user by name, so any name matches. */
const dashboardHeading = new RegExp(
  `^${escapeRegExp(t("dashboard.welcome", { name: "\u0000" })).replace("\u0000", ".+")}$`,
);

const pages: { name: string; path: string; heading: string | RegExp; status?: number }[] = [
  { name: "Dashboard", path: "/", heading: dashboardHeading },
  { name: "Websites", path: "/websites", heading: t("websitesPage.title") },
  { name: "Onboarding", path: "/onboarding", heading: t("onboarding.title") },
  { name: "Onboarding of a site", path: "/onboarding?site=0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01", heading: t("onboarding.title") },
  {
    name: "Website settings",
    path: "/websites/0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01/settings",
    heading: t("siteSettings.title", { name: "Open Metrics" }),
  },
  // The loading skeleton streams before the site is looked up, so the not-found page arrives with status 200.
  { name: "Unknown website's settings", path: "/websites/not-a-site/settings", heading: t("notFound.title") },
  { name: "Events", path: "/events", heading: t("eventsPage.title") },
  { name: "Explorer", path: "/explorer", heading: t("explorerPage.title") },
  { name: "Event Schemas", path: "/schemas", heading: t("schemas.title") },
  { name: "New event schema", path: "/schemas/new?event=purchase", heading: t("schemas.editor.newTitle") },
  { name: "Event schema", path: "/schemas/signup", heading: "signup" },
  { name: "Edit event schema", path: "/schemas/signup/edit", heading: t("schemas.editor.editTitle", { name: "signup" }) },
  { name: "Unknown event schema", path: "/schemas/unknown", heading: "unknown" },
  { name: "Data quality", path: "/quality", heading: t("quality.title") },
  { name: "Data quality of today", path: "/quality?days=1", heading: t("quality.title") },
  { name: "Playground", path: "/playground", heading: t("playground.title") },
  { name: "Playground of staging", path: "/playground?environment=staging", heading: t("playground.title") },
  { name: "Goals", path: "/goals", heading: t("goalsPage.title") },
  { name: "Funnels", path: "/funnels", heading: t("funnelsPage.title") },
  { name: "Reports", path: "/reports", heading: t("reportsPage.title") },
  { name: "Developers", path: "/developers", heading: t("devPage.title") },
  { name: "Billing", path: "/billing", heading: t("billingPage.title") },
  { name: "Settings", path: "/settings", heading: t("settingsPage.title") },
  { name: "Docs", path: "/docs", heading: t("docs.title") },
  { name: "Installation docs", path: "/docs/installation", heading: t("docs.installation.title") },
  { name: "Glossary docs", path: "/docs/glossary", heading: t("docs.glossary.title") },
  { name: "Privacy docs", path: "/docs/privacy", heading: t("docs.privacy.title") },
  { name: "Guarantees docs", path: "/docs/guarantees", heading: t("docs.guarantees.title") },
  { name: "First-party proxy docs", path: "/docs/proxy", heading: t("docs.proxy.title") },
  { name: "Stats API docs", path: "/docs/stats-api", heading: t("docs.statsApi.title") },
  { name: "Support docs", path: "/docs/support", heading: t("docs.support.title") },
  { name: "Metric glossary", path: "/glossary", heading: t("glossary.title") },
  { name: "Community", path: "/community", heading: t("nav.community") },
  { name: "404", path: "/this-page-does-not-exist", heading: t("notFound.title"), status: 404 },
];

/** Opens the page and waits until its heading is shown and streamed content has loaded. */
async function open(page: Page, path: string, heading: string | RegExp) {
  const response = await page.goto(path);
  await expect(page.getByRole("heading", { level: 1 })).toHaveText(heading);
  await page.waitForLoadState("networkidle");
  return response;
}

for (const { name, path, heading, status = 200 } of pages) {
  test.describe(`${name} (${path})`, () => {
    test("renders without errors", async ({ page }) => {
      const errors: string[] = [];
      page.on("pageerror", (error) => errors.push(`page error: ${error.message}`));
      page.on("console", (message) => {
        // The browser reports the 404 page's own status as a failed resource.
        if (message.type() === "error" && !(status === 404 && message.text().includes("404"))) {
          errors.push(`console error: ${message.text()}`);
        }
      });

      const response = await open(page, path, heading);

      expect(response?.status(), "HTTP status").toBe(status);
      await expect(page.getByRole("main")).toBeVisible();
      const overflow = await page.evaluate(
        () => document.documentElement.scrollWidth - document.documentElement.clientWidth,
      );
      expect(overflow, "horizontal overflow in px").toBeLessThanOrEqual(0);
      expect(errors, "browser errors").toEqual([]);
    });

    test("has no serious or critical accessibility violations", async ({ page }) => {
      await open(page, path, heading);

      const { violations } = await new AxeBuilder({ page }).withTags(WCAG_TAGS).analyze();
      const blocking = violations
        .filter((violation) => violation.impact === "serious" || violation.impact === "critical")
        .map(
          (violation) =>
            `${violation.impact} ${violation.id}: ${violation.help} (${violation.nodes.length} node(s), e.g. ${violation.nodes[0]?.target.join(" ")})`,
        );

      expect(blocking, "serious or critical axe violations").toEqual([]);
    });
  });
}

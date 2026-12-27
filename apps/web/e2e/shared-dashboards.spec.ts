import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";

// Settings → Sharing and the public page of a shared link, against the mock API (API_MOCKING=enabled), which answers
// with the contract's examples: two links, and a dashboard of example.com with every view. The backend's integration
// tests cover the tokens, passwords, expiry and limits; the unit tests the password form and each refusal.

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];
const TOKEN = "kq3V9xZr1mT8pW2sY6bN4cH0fJ7dL5aQ9eR3uI1oP2g";

async function blockingViolations(page: Page): Promise<string[]> {
  await page.waitForFunction(() =>
    document
      .getAnimations()
      .every((animation) => animation.playState !== "running" || animation.effect?.getTiming().iterations === Infinity),
  );
  const { violations } = await new AxeBuilder({ page }).include("main").withTags(WCAG_TAGS).analyze();
  return violations
    .filter((violation) => violation.impact === "serious" || violation.impact === "critical")
    .map((violation) => `${violation.impact} ${violation.id}: ${violation.help} (${violation.nodes[0]?.target.join(" ")})`);
}

test.describe("Settings → Sharing", () => {
  test("lists the links, without serious axe violations", async ({ page }) => {
    await page.goto("/settings?tab=sharing");
    await expect(page.getByRole("tab", { name: t("settingsPage.tabSharing") })).toHaveAttribute("aria-selected", "true");
    const list = page.getByRole("list", { name: t("sharing.listLabel") });
    await expect(list.getByRole("listitem")).toHaveCount(2);
    await expect(list.getByRole("listitem").first()).toContainText(`Board${t("sharing.withPassword")}`);
    await expect(list.getByRole("listitem").nth(1)).toContainText(t("sharing.noExpiry"));
    expect(await blockingViolations(page), "serious or critical axe violations").toEqual([]);
  });

  test("creates a link and shows it once", async ({ page }) => {
    await page.goto("/settings?tab=sharing");
    const form = page.getByRole("form", { name: t("sharing.formLabel") });
    // Input before the page has hydrated is lost, so fill and press again until the form answers.
    await expect(async () => {
      await form.getByLabel(t("sharing.name")).fill("Board");
      await form.getByRole("button", { name: t("sharing.create") }).click();
      await expect(form.getByText(t("sharing.created"))).toBeVisible({ timeout: 2_000 });
    }).toPass();
    await expect(form.getByLabel(t("sharing.newLink"))).toHaveText(/\/share\/[A-Za-z0-9_-]{43}$/);
  });

  test("revokes a link after confirming", async ({ page }) => {
    await page.goto("/settings?tab=sharing");
    await page.getByRole("button", { name: `${t("sharing.revoke")} Public stats page` }).click();
    const confirm = page.getByRole("group", { name: t("sharing.confirmRevoke", { name: "Public stats page" }) });
    await confirm.getByRole("button", { name: t("sharing.revoke") }).click();
    await expect(confirm.getByRole("button", { name: t("sharing.revoke") })).toBeEnabled();
    await expect(page.getByRole("main").getByRole("alert")).toHaveCount(0);
  });
});

test.describe("a shared dashboard", () => {
  // Signed out: a shared link is for people without an account.
  test.beforeEach(async ({ context, baseURL }) => {
    await context.addCookies([{ name: "om_fixtures_signed_out", value: "1", url: baseURL! }]);
  });

  test("shows the shared views without the app around them, without serious axe violations", async ({ page }) => {
    await page.goto(`/share/${TOKEN}`);
    await expect(page).toHaveURL(new RegExp(`/share/${TOKEN}$`));
    await expect(page.getByRole("heading", { level: 1, name: "example.com" })).toBeVisible();
    await expect(page.getByRole("region", { name: t("share.totals") })).toBeVisible();
    await expect(page.getByRole("rowheader", { name: "Signup" })).toBeVisible();
    // The token is the key: the page is not indexed and sends no referrer with its own links.
    await expect(page.locator('meta[name="robots"]')).toHaveAttribute("content", /noindex/);
    await expect(page.locator('meta[name="referrer"]')).toHaveAttribute("content", "no-referrer");
    await expect(page.getByRole("link", { name: t("nav.settings") })).toHaveCount(0);
    await expect(page.getByRole("main").getByRole("button", { name: "Germany" })).toHaveCount(0);
    expect(await blockingViolations(page), "serious or critical axe violations").toEqual([]);
  });

  test("switches the range with a link", async ({ page }) => {
    await page.goto(`/share/${TOKEN}`);
    const ranges = page.getByRole("navigation", { name: t("share.ranges") });
    await expect(ranges.getByRole("link", { name: t("topbar.range.30d") })).toHaveAttribute("aria-current", "page");
    await ranges.getByRole("link", { name: t("topbar.range.7d") }).click();
    await expect(page).toHaveURL(/\?range=7d$/);
    await expect(ranges.getByRole("link", { name: t("topbar.range.7d") })).toHaveAttribute("aria-current", "page");
  });

  test("says a malformed link doesn't work", async ({ page }) => {
    await page.goto("/share/not-a-token");
    await expect(page.getByRole("heading", { name: t("share.goneTitle") })).toBeVisible();
    await expect(page.getByRole("main").getByRole("alert")).toContainText(t("share.gone"));
  });
});

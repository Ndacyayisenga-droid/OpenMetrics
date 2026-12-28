import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";

// Account security in Settings → General and the page for a missing second factor, against the mock API
// (API_MOCKING=enabled). The mock's user owns Open Metrics and has the contract's two example sessions; in fixture mode
// no session is this browser's, so both can be signed out. The mock answers every change of the organization with the
// contract's example, which requires two-factor authentication.

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

async function blockingViolations(page: Page, include = "body"): Promise<string[]> {
  await page.waitForFunction(() =>
    document
      .getAnimations()
      .every((animation) => animation.playState !== "running" || animation.effect?.getTiming().iterations === Infinity),
  );
  const { violations } = await new AxeBuilder({ page }).include(include).withTags(WCAG_TAGS).analyze();
  return violations
    .filter((violation) => violation.impact === "serious" || violation.impact === "critical")
    .map((violation) => `${violation.impact} ${violation.id}: ${violation.help} (${violation.nodes[0]?.target.join(" ")})`);
}

test("requires two-factor authentication and signs out a session, without serious axe violations", async ({ page }) => {
  await page.goto("/settings");
  const toggle = page.getByRole("switch", { name: t("security.mfaRequire") });
  await expect(toggle).not.toBeChecked();
  const sessions = page.getByRole("list", { name: t("security.sessionsLabel") });
  await expect(sessions.getByRole("listitem")).toHaveCount(2);
  await expect(sessions.getByText("Safari on macOS")).toBeVisible();
  expect(await blockingViolations(page, "main"), "serious or critical axe violations").toEqual([]);

  // Clicked until the page has hydrated and the change is saved.
  await expect(async () => {
    await toggle.click();
    await expect(toggle).toBeChecked({ timeout: 2_000 });
  }).toPass();

  await page.getByRole("button", { name: /^Sign out Firefox on Linux/ }).click();
  await expect(sessions.getByRole("listitem")).toHaveCount(1);
  await expect(sessions.getByText("Firefox on Linux")).toHaveCount(0);
});

test("explains a required second factor and links to the account page", async ({ page }) => {
  await page.goto("/mfa-required");
  await expect(page.getByRole("heading", { name: t("mfaRequired.title") })).toBeVisible();
  await expect(page.getByRole("link", { name: new RegExp(t("mfaRequired.setUp")) })).toHaveAttribute("href", /^https?:\/\//);
  expect(await blockingViolations(page, "main"), "serious or critical axe violations").toEqual([]);

  await page.getByRole("button", { name: t("mfaRequired.continue") }).click();
  await expect(page).toHaveURL(/\/$/);
});

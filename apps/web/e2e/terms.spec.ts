import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";

// Accepting the terms of service (#401) against the mock API (API_MOCKING=enabled): the mock's user has not accepted
// version 2027-01-15, and the mock answers acceptTerms with the contract's example. In fixture mode nothing sends the
// user to /terms (the backend's 403 terms_not_accepted does), so the tests open it directly.

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

async function blockingViolations(page: Page): Promise<string[]> {
  const { violations } = await new AxeBuilder({ page }).withTags(WCAG_TAGS).analyze();
  return violations
    .filter((violation) => violation.impact === "serious" || violation.impact === "critical")
    .map((violation) => `${violation.impact} ${violation.id}: ${violation.help} (${violation.nodes[0]?.target.join(" ")})`);
}

test("asks to accept the terms with links to the documents, then opens the dashboard", async ({ page }) => {
  await page.goto("/terms");
  await expect(page.getByRole("heading", { level: 1, name: t("terms.title") })).toBeVisible();
  await expect(page.getByRole("link", { name: new RegExp(`^${t("terms.linkTerms")}`) })).toHaveAttribute("href", /\/terms$/);
  await expect(page.getByRole("link", { name: new RegExp(`^${t("terms.linkPrivacy")}`) })).toHaveAttribute("href", /\/privacy$/);
  await expect(page.getByRole("link", { name: new RegExp(`^${t("terms.linkDpa")}`) })).toHaveAttribute("href", /\/dpa$/);
  expect(await blockingViolations(page), "serious or critical axe violations").toEqual([]);

  // Ticked until the page has hydrated.
  const box = page.getByRole("checkbox", { name: t("terms.checkbox") });
  await expect(async () => {
    await box.check();
    await expect(box).toBeChecked({ timeout: 2_000 });
  }).toPass();
  await page.getByRole("button", { name: t("terms.accept") }).click();
  await expect(page).toHaveURL(/\/$/);
});

test("lists the legal pages in Settings", async ({ page }) => {
  await page.goto("/settings");
  await expect(page.getByText(t("legal.title"), { exact: true })).toBeVisible();
  await expect(page.getByRole("link", { name: new RegExp(`^${t("legal.subprocessors")}`) })).toHaveAttribute("href", /\/subprocessors$/);
});

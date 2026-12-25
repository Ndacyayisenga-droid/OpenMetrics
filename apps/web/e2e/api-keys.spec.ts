import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";

// The API keys panel of the API & SDKs page against the mock API (API_MOCKING=enabled): it answers with the
// contract's examples, so the list does not change after a write; tests against the backend cover persistence.

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

async function blockingViolations(page: Page): Promise<string[]> {
  const { violations } = await new AxeBuilder({ page }).include('[role="dialog"]').withTags(WCAG_TAGS).analyze();
  return violations
    .filter((violation) => violation.impact === "serious" || violation.impact === "critical")
    .map((violation) => `${violation.impact} ${violation.id}: ${violation.help} (${violation.nodes[0]?.target.join(" ")})`);
}

test.beforeEach(async ({ page }) => {
  await page.goto("/developers");
  await expect(page.getByRole("list", { name: t("apiKeys.title") })).toBeVisible();
});

test("creates an API key and shows its secret once", async ({ page }) => {
  const keys = page.getByRole("list", { name: t("apiKeys.title") });
  await expect(keys.getByRole("listitem")).toHaveCount(2);
  await expect(keys).toContainText("om_sk_7Hq2LmZ9…");

  await page.getByRole("button", { name: t("apiKeys.create") }).click();
  const dialog = page.getByRole("dialog", { name: t("apiKeys.createTitle") });
  await expect(dialog).toBeVisible();
  expect(await blockingViolations(page), "serious or critical axe violations").toEqual([]);
  await dialog.getByLabel(t("apiKeys.name")).fill("Checkout service");
  await dialog.getByRole("button", { name: t("apiKeys.createConfirm") }).click();

  const shown = page.getByRole("dialog", { name: t("apiKeys.secretTitle") });
  await expect(shown.getByLabel(t("apiKeys.secretLabel", { name: "Checkout service" }))).toHaveText(/^om_sk_[A-Za-z0-9]{40}$/);
  expect(await blockingViolations(page), "serious or critical axe violations on the secret").toEqual([]);
  await shown.getByRole("button", { name: t("apiKeys.done") }).click();
  await expect(shown).toBeHidden();
  await expect(page.getByText(/om_sk_[A-Za-z0-9]{40}/)).toHaveCount(0);
});

test("asks before revoking an API key", async ({ page }) => {
  await page.getByRole("button", { name: t("apiKeys.revokeLabel", { name: "Checkout service" }) }).click();
  const dialog = page.getByRole("dialog", { name: t("apiKeys.revokeTitle", { name: "Checkout service" }) });
  await expect(dialog).toBeVisible();
  expect(await blockingViolations(page), "serious or critical axe violations").toEqual([]);
  await dialog.getByRole("button", { name: t("apiKeys.revokeConfirm") }).click();
  await expect(dialog).toBeHidden();
});

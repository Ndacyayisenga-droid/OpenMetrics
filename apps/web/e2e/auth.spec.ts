import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";

// Sign-in, protection and sign-out in fixture mode (the Playwright server runs with AUTH_MOCKING): the
// same pages, redirects and actions as with the identity provider, without one. The flow against the
// local Zitadel is checked by hand (docs/identity.md, "Web app").

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

async function signOut(page: Page) {
  await page.goto("/");
  await page.getByRole("button", { name: /^Account menu for / }).click();
  await page.getByRole("menuitem", { name: t("topbar.signOut") }).click();
  await expect(page).toHaveURL(/\/login$/);
  await expect(page).toHaveTitle(`${t("auth.signIn.pageTitle")} · ${t("app.name")}`);
}

test("shows the signed-in user in the account menu", async ({ page }) => {
  await page.goto("/");
  await page.getByRole("button", { name: "Account menu for Ada Lovelace" }).click();

  await expect(page.getByText("ada@example.com")).toBeVisible();
  await expect(page.getByRole("menuitem", { name: t("topbar.signOut") })).toBeVisible();
});

test("signs out, protects every page and signs in again to the page asked for", async ({ page }) => {
  // WHEN
  await signOut(page);

  // THEN
  await expect(page.getByRole("heading", { level: 1 })).toHaveText(t("auth.signIn.title"));
  await page.goto("/websites?tab=all");
  await expect(page).toHaveURL(/\/login\?callbackUrl=%2Fwebsites%3Ftab%3Dall$/);

  await page.getByRole("button", { name: t("auth.signIn.button") }).click();
  await expect(page).toHaveURL(/\/websites\?tab=all$/);
  await expect(page.getByRole("heading", { level: 1 })).toHaveText(t("websitesPage.title"));
});

test("does not send the user to another site after sign-in", async ({ page }) => {
  await signOut(page);

  await page.goto("/login?callbackUrl=https%3A%2F%2Fevil.example%2F");
  await page.getByRole("button", { name: t("auth.signIn.button") }).click();

  await expect(page).toHaveURL(/^http:\/\/localhost:\d+\/$/);
});

test("explains an expired session", async ({ page }) => {
  await signOut(page);

  await page.goto("/login?error=SessionExpired");

  await expect(page.getByRole("alert").filter({ hasText: /\S/ })).toHaveText(t("auth.error.SessionExpired"));
});

test("the sign-in page has no serious or critical accessibility violations", async ({ page }) => {
  await signOut(page);

  const { violations } = await new AxeBuilder({ page }).withTags(WCAG_TAGS).analyze();
  const blocking = violations
    .filter((violation) => violation.impact === "serious" || violation.impact === "critical")
    .map((violation) => `${violation.impact} ${violation.id}: ${violation.help} (e.g. ${violation.nodes[0]?.target.join(" ")})`);

  expect(blocking, "serious or critical axe violations").toEqual([]);
});

test("deletes the account from Settings after a confirmation and signs out", async ({ page }) => {
  // GIVEN
  await page.goto("/settings");
  await expect(page.getByRole("link", { name: new RegExp(t("settingsPage.security")) })).toHaveAttribute(
    "href",
    /^https:\/\//,
  );

  // WHEN
  await page.getByRole("button", { name: t("settingsPage.deleteAccount") }).click();
  const dialog = page.getByRole("dialog", { name: t("settingsPage.deleteAccountTitle") });
  await expect(dialog).toBeVisible();
  const { violations } = await new AxeBuilder({ page }).withTags(WCAG_TAGS).include("[role=dialog]").analyze();
  expect(violations.filter((violation) => violation.impact === "serious" || violation.impact === "critical"))
    .toEqual([]);
  await dialog.getByRole("button", { name: t("settingsPage.deleteAccountConfirm") }).click();

  // THEN
  await expect(page).toHaveURL(/\/login$/);
});

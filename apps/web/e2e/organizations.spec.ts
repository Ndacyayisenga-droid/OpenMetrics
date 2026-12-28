import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";

// The organization switcher, against the mock API (API_MOCKING=enabled), whose user is in two organizations: Open
// Metrics (owner, shown by default) and Riverside Bakery (admin). The choice is kept in a cookie; the mock's answers
// do not depend on it, so these tests check the switcher, the cookie and the page shown, not the data.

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

/** The switcher: in the top bar from `lg`, in the menu below. */
async function switcher(page: Page, isMobile: boolean) {
  if (isMobile) await page.getByRole("button", { name: t("nav.openMenu") }).click();
  return page.getByRole("button", { name: new RegExp(`^${t("organizations.select")}:`) });
}

test("switches to another organization and keeps it, without serious axe violations", async ({ page, context, isMobile }) => {
  await page.goto("/settings?tab=team");
  const button = await switcher(page, isMobile);
  await expect(button).toHaveAccessibleName(/Open Metrics$/);

  // Clicked until the page has hydrated and the menu opens.
  await expect(async () => {
    await button.click();
    await expect(page.getByRole("menuitemradio", { name: /Riverside Bakery/ })).toBeVisible({ timeout: 2_000 });
  }).toPass();
  await expect(page.getByRole("menuitemradio", { name: /Open Metrics/ })).toHaveAttribute("aria-checked", "true");
  expect(await blockingViolations(page, "[role=menu]"), "serious or critical axe violations in the menu").toEqual([]);
  await page.getByRole("menuitemradio", { name: /Riverside Bakery/ }).click();

  // The dashboard, or onboarding: the mock gives Riverside Bakery no sites.
  await expect(page).toHaveURL(/\/(onboarding)?$/);
  await expect(async () => {
    const cookies = await context.cookies();
    expect(cookies.find((cookie) => cookie.name === "om_organization")).toMatchObject({
      value: "0193c2a0-1b2c-7d3e-8f4a-5b6c7d8e9f01",
      httpOnly: true,
    });
  }).toPass();
  await page.reload();
  await expect(await switcher(page, isMobile)).toHaveAccessibleName(/Riverside Bakery$/);
});

test("creates an organization and shows it", async ({ page, isMobile }) => {
  await page.goto("/");
  const button = await switcher(page, isMobile);
  await expect(async () => {
    await button.click();
    await expect(page.getByRole("menuitem", { name: t("organizations.create") })).toBeVisible({ timeout: 2_000 });
  }).toPass();
  await page.getByRole("menuitem", { name: t("organizations.create") }).click();

  const dialog = page.getByRole("dialog", { name: t("organizations.createTitle") });
  await dialog.getByLabel(t("organizations.name")).fill("Client Ltd");
  expect(await blockingViolations(page, "[role=dialog]"), "serious or critical axe violations in the dialog").toEqual([]);
  await dialog.getByRole("button", { name: t("organizations.createButton") }).click();
  await expect(dialog).toHaveCount(0);

  // The mock lists the contract's created organization under the seed's name.
  await page.reload();
  await expect(await switcher(page, isMobile)).toHaveAccessibleName(/Riverside Bakery$/);
});

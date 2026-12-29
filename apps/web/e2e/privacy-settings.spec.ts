import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";

// Settings → Privacy against the mock API (API_MOCKING=enabled). The mock answers reads and changes with the
// contract's examples or its seeds, so a change is answered but not stored; tests against the backend cover that.

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

async function blockingViolations(page: Page, scope = "main"): Promise<string[]> {
  await page.waitForFunction(() =>
    document
      .getAnimations()
      .every((animation) => animation.playState !== "running" || animation.effect?.getTiming().iterations === Infinity),
  );
  const { violations } = await new AxeBuilder({ page }).include(scope).withTags(WCAG_TAGS).analyze();
  return violations
    .filter((violation) => violation.impact === "serious" || violation.impact === "critical")
    .map((violation) => `${violation.impact} ${violation.id}: ${violation.help} (${violation.nodes[0]?.target.join(" ")})`);
}

test.beforeEach(async ({ page }) => {
  await page.goto("/settings?tab=privacy");
  await expect(page.getByRole("tab", { name: t("settingsPage.tabPrivacy"), selected: true })).toBeVisible();
});

test("shows every privacy setting of the current website without serious axe violations", async ({ page }) => {
  await expect(page.getByText(t("privacySettings.site", { name: "Open Metrics" }))).toBeVisible();
  await expect(page.getByLabel(t("retention.label"))).toBeVisible();
  await expect(page.getByRole("link", { name: t("retention.docs"), exact: false })).toHaveAttribute("href", "https://docs.open-metrics.com/data/guarantees/#retention");
  await expect(page.getByRole("group", { name: t("locationPrecision.title") })).toBeVisible();
  await expect(page.getByRole("switch", { name: t("dnt.label") })).toBeVisible();
  await expect(page.getByLabel(t("exclusions.paths"))).toBeVisible();
  await expect(page.getByText(t("ownVisits.undo"))).toBeVisible();
  expect(await blockingViolations(page), "serious or critical axe violations").toEqual([]);
});

test("asks before a shorter retention deletes data, then saves it", async ({ page }) => {
  const retention = page.getByLabel(t("retention.label"));
  await expect(retention).toHaveValue("24");
  await retention.selectOption("3");
  await page.getByRole("button", { name: t("retention.save") }).click();

  const dialog = page.getByRole("dialog", { name: t("retention.lowerTitle", { months: t("retention.months", { months: 3 }) }) });
  await expect(dialog).toBeVisible();
  expect(await blockingViolations(page, '[role="dialog"]'), "serious or critical axe violations in the dialog").toEqual([]);
  await dialog.getByRole("button", { name: t("retention.lowerConfirm") }).click();
  await expect(dialog).toBeHidden();
  await expect(page.getByText(t("retention.saved"), { exact: true })).toBeVisible();
});

test("saves the location precision with the keyboard", async ({ page }) => {
  // The mock answers with the contract's example, which stores the country only.
  const group = page.getByRole("group", { name: t("locationPrecision.title") });
  const country = group.getByRole("radio", { name: new RegExp(`^${t("locationPrecision.country")}`) });
  await expect(country).toBeChecked();
  await country.focus();
  // Arrow keys move between radio buttons and choose the next one: Country only → City (wrapping).
  await page.keyboard.press("ArrowDown");
  await expect(group.getByRole("status")).toHaveText(t("locationPrecision.saved"));
});

test("saves whether Do-Not-Track is honoured", async ({ page }) => {
  // The mock answers both the read and the change with the contract's example, which honours Do-Not-Track.
  const toggle = page.getByRole("switch", { name: t("dnt.label") });
  await expect(toggle).toBeChecked();
  await toggle.click();
  await expect(page.getByText(t("dnt.on"))).toBeVisible();
});

test("shows the API's field errors next to the excluded pages, and saves a valid list", async ({ page }) => {
  // The mock API answers with the contract's example: /admin/** and /preview/*, an IPv4 and an IPv6 range.
  const pages = page.getByLabel(t("exclusions.paths"));
  await expect(pages).toHaveValue("/admin/**\n/preview/*");
  await expect(page.getByLabel(t("exclusions.ranges"))).toHaveValue("203.0.113.0/24\n2001:db8:1234::/48");

  const card = page.locator("form").filter({ has: pages });
  await pages.fill("/admin/**\nstaging");
  await card.getByRole("button", { name: t("exclusions.save") }).click();
  await expect(card.getByText(t("exclusions.invalidPaths", { lines: "2" }))).toBeVisible();
  await expect(pages).toHaveAttribute("aria-invalid", "true");

  await pages.fill("/admin/**\n/staging/**");
  await card.getByRole("button", { name: t("exclusions.save") }).click();
  await expect(card.getByRole("status")).toHaveText(t("exclusions.saved"));
});

import AxeBuilder from "@axe-core/playwright";
import { expect, test } from "@playwright/test";
import { t } from "../src/lib/messages";

// The data-quality view against the mock API, which answers with the contract's example (signup with rejections and
// warnings, pageviews with duplicates, unnamed rejections, five metered days).

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

test("shows rejected, warned and duplicate events per event name and leads to the Explorer", async ({ page, isMobile }) => {
  await page.goto("/");
  if (isMobile) await page.getByRole("button", { name: t("nav.openMenu") }).click();
  await page.getByRole("navigation", { name: "Primary" }).getByRole("link", { name: t("nav.quality") }).click();
  await expect(page.getByRole("heading", { name: t("quality.title"), level: 1 })).toBeVisible();

  const totals = page.getByRole("region", { name: t("quality.totals") });
  await expect(totals.getByText("18,452")).toBeVisible();
  await expect(totals.getByText(t("quality.received", { count: "18,628" }))).toBeVisible();

  const byEvent = page.getByRole("table").first();
  await expect(byEvent.getByRole("row").nth(1)).toContainText("signup");
  await expect(byEvent.getByText(t("quality.noName"))).toBeVisible();
  await expect(page.getByRole("cell", { name: "schema_violation" })).toBeVisible();
  await expect(page.getByRole("cell", { name: "Dec 20, 2026" })).toBeVisible();

  const axe = await new AxeBuilder({ page }).withTags(WCAG_TAGS).analyze();
  expect(axe.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);

  await page.getByRole("navigation", { name: t("quality.rangeLabel") }).getByRole("link", { name: t("quality.days.14") }).click();
  await expect(page).toHaveURL(/days=14/);
  await expect(page.getByRole("link", { name: t("quality.days.14") })).toHaveAttribute("aria-current", "page");

  await byEvent.getByRole("link", { name: "signup" }).click();
  await expect(page).toHaveURL(/\/explorer\?.*event=signup/);
  await expect(page.getByRole("heading", { name: t("explorerPage.title"), level: 1 })).toBeVisible();
});

test("flags a day of unusual traffic and deletes its events after confirmation", async ({ page }) => {
  // The mock API's example flags Dec 19, 2026 (14,820 events, 5.6 times the usual 2,640).
  await page.goto("/");
  const onDashboard = page.getByRole("region", { name: t("spikes.title") });
  await expect(onDashboard.getByRole("listitem")).toContainText("Dec 19, 2026");

  await page.goto("/quality");
  const flags = page.getByRole("region", { name: t("spikes.title") });
  await expect(flags.getByRole("listitem")).toContainText("14,820 events, 5.6× the usual 2,640");

  const axe = await new AxeBuilder({ page }).withTags(WCAG_TAGS).analyze();
  expect(axe.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);

  await flags.getByRole("button", { name: t("spikes.delete") }).click();
  const dialog = page.getByRole("dialog");
  await expect(dialog).toContainText("Dec 19, 2026");
  await dialog.getByRole("button", { name: t("spikes.deleteConfirm") }).click();
  await expect(dialog).toBeHidden();
  await expect(flags.getByRole("status")).toHaveText(t("spikes.requested"));
});

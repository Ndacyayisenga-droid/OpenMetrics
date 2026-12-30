import AxeBuilder from "@axe-core/playwright";
import { expect, test } from "@playwright/test";
import { t } from "../src/lib/messages";

// The live page against the mock API, which answers with the contract's example (StatsLive): 7 visitors now and
// 30 minutes ending at 11:02 UTC on Dec 13, 2026. The mock's site is in Europe/Berlin, so the minutes show an hour later.

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

test("opens the live page from the navigation and shows the live activity", async ({ page, isMobile }) => {
  await page.goto("/");
  if (isMobile) await page.getByRole("button", { name: t("nav.openMenu") }).click();
  await page.getByRole("navigation", { name: "Primary" }).getByRole("link", { name: t("nav.live") }).click();

  await expect(page).toHaveURL(/\/live/);
  await expect(page.getByRole("heading", { name: t("livePage.title"), level: 1 })).toBeVisible();
  const minutes = page.getByRole("table", { name: t("livePage.minutes") });
  await expect(minutes.locator("tbody tr")).toHaveCount(30);
  // The dashboard stays mounted, hidden, after the navigation; only the visible count is the live page's. For a
  // moment after the navigation both are visible, so wait for one before reading it (strict mode does not retry).
  const visitorsNow = page.getByText(t("visitorsNow.label"), { exact: true }).filter({ visible: true });
  await expect(visitorsNow).toHaveCount(1);
  await expect(visitorsNow.locator("xpath=preceding-sibling::span[1]")).toHaveText("7");
  await expect(minutes.locator("tbody tr").last()).toContainText("12:02");

  const pages = page.getByRole("table", { name: t("livePage.pages") });
  await expect(pages.getByRole("rowheader", { name: "/pricing" })).toBeVisible();
  const sources = page.getByRole("table", { name: t("livePage.sources") });
  await expect(sources.getByRole("rowheader", { name: t("livePage.direct") })).toBeVisible();

  const axe = await new AxeBuilder({ page }).withTags(WCAG_TAGS).analyze();
  expect(axe.violations.filter((v) => v.impact === "serious" || v.impact === "critical")).toEqual([]);
});

test("keeps the page's filters on the live page", async ({ page }) => {
  await page.goto("/live?filter=page:is:/pricing");

  await expect(page.getByRole("heading", { name: t("livePage.title"), level: 1 })).toBeVisible();
  const filterBar = page.getByRole("group", { name: t("filters.title") });
  await expect(filterBar.getByRole("button", { name: t("filters.remove", { filter: "Page is /pricing" }) })).toBeVisible();
  await expect(page.getByRole("table", { name: t("livePage.minutes") }).locator("tbody tr")).toHaveCount(30);
});

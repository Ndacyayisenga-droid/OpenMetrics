import { expect, test, type Page } from "@playwright/test";
import { t } from "../src/lib/messages";

// How the app behaves while data loads: pages already on screen stay there, pages seen a moment ago come back
// without loading again. Against the mock API (API_MOCKING=enabled).

/** The number on the dashboard's Visitors card. */
const visitors = (page: Page) =>
  page.getByRole("heading", { name: t("stats.visitors"), exact: true }).locator("xpath=../following-sibling::div/p[1]");

/** Counts the loading skeletons (PageSkeleton, its "Loading…" status) put into the page area from now on. */
async function countSkeletons(page: Page, loading = t("common.loading")) {
  await page.evaluate((loading) => {
    const seen = { count: 0 };
    (window as unknown as { skeletons: typeof seen }).skeletons = seen;
    const isSkeleton = (node: Node) =>
      node instanceof Element &&
      [node, ...node.querySelectorAll('[role="status"]')].some(
        (element) => element.getAttribute("role") === "status" && element.textContent?.startsWith(loading),
      );
    new MutationObserver((mutations) => {
      for (const mutation of mutations) seen.count += [...mutation.addedNodes].filter(isSkeleton).length;
    }).observe(document.querySelector("main")!, { childList: true, subtree: true });
  }, loading);
  return () => page.evaluate(() => (window as unknown as { skeletons: { count: number } }).skeletons.count);
}

/** Page requests the router sends on a click, leaving out prefetches of links on screen. */
function navigationRequests(page: Page) {
  const urls: string[] = [];
  page.on("request", (request) => {
    const headers = request.headers();
    if (headers.rsc && !headers["next-router-prefetch"]) urls.push(new URL(request.url()).pathname);
  });
  return urls;
}

test("keeps the dashboard on screen, marked busy, while another range loads", async ({ page }) => {
  await page.goto("/");
  await expect(visitors(page)).toHaveText("484,084");
  const skeletons = await countSkeletons(page);
  // Hold the new range's data back a moment, so the time in between can be looked at.
  let release!: () => void;
  const held = new Promise<void>((resolve) => (release = resolve));
  await page.route(/[?&]_rsc=/, async (route) => {
    await held;
    await route.continue();
  });

  await page.getByRole("button", { name: new RegExp(`^${t("topbar.range")}:`) }).click();
  await page.getByRole("menuitemradio", { name: t("topbar.range.7d") }).click();

  await expect(page.getByRole("main")).toHaveAttribute("aria-busy", "true");
  await expect(visitors(page)).toHaveText("484,084");
  release();
  await expect(visitors(page)).toHaveText("201,884");
  await expect(page.getByRole("main")).toHaveAttribute("aria-busy", "false");
  expect(await skeletons()).toBe(0);
});

/** Follows a link in the primary navigation, which below the lg breakpoint is behind the menu button. */
async function navigate(page: Page, name: string) {
  const menu = page.getByRole("button", { name: t("nav.openMenu") });
  if (await menu.isVisible()) await menu.click();
  await page.getByRole("navigation", { name: t("nav.primary") }).getByRole("link", { name }).click();
}

test("shows a page visited a moment ago again without loading it", async ({ page }) => {
  await page.goto("/websites");
  await expect(page.getByRole("heading", { level: 1 })).toHaveText(t("websitesPage.title"));
  await navigate(page, t("nav.billing"));
  await expect(page.getByRole("heading", { level: 1 })).toHaveText(t("billingPage.title"));
  const requests = navigationRequests(page);
  const skeletons = await countSkeletons(page);

  await navigate(page, t("nav.websites"));

  await expect(page.getByRole("heading", { level: 1 })).toHaveText(t("websitesPage.title"));
  expect(requests).toEqual([]);
  expect(await skeletons()).toBe(0);
});

test("keeps the plan card inside the dark sidebar on a short window, scrolling the sidebar", async ({ page }, testInfo) => {
  test.skip(testInfo.project.name !== "desktop", "the desktop sidebar only shows from the lg breakpoint");
  await page.setViewportSize({ width: 1280, height: 600 });
  await page.goto("/settings");
  const sidebar = page.locator("aside");
  const planText = sidebar.getByText(t("plan.text"));
  await planText.scrollIntoViewIfNeeded();
  await expect(planText).toBeInViewport();
  const [text, aside] = await Promise.all([planText.boundingBox(), sidebar.boundingBox()]);
  expect(text!.y + text!.height).toBeLessThanOrEqual(aside!.y + aside!.height);
  expect(await sidebar.evaluate((element) => element.scrollTop)).toBeGreaterThan(0);
});

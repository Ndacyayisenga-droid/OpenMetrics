import { expect, test } from "@playwright/test";

// Reflow (WCAG 1.4.10, #402): at 320 CSS pixels wide, the width of a phone at 400% zoom, the main journeys' pages
// do not scroll sideways. Wide tables and charts may scroll inside their own container.

const SEED_SITE = "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01";
const PAGES = [
  "/",
  "/onboarding",
  "/websites",
  `/websites/${SEED_SITE}/settings`,
  "/billing",
  "/settings",
  "/settings?tab=team",
  "/settings?tab=notifications",
  "/settings?tab=data",
  "/reports",
  "/goals",
  "/funnels",
  "/explorer",
  "/terms",
  "/docs/installation",
  "/docs/support",
];

test.use({ viewport: { width: 320, height: 640 } });

for (const path of PAGES) {
  test(`${path} does not scroll sideways at 320 pixels`, async ({ page }, testInfo) => {
    test.skip(testInfo.project.name !== "desktop", "one viewport is enough");
    await page.goto(path);
    await expect(page.getByRole("main")).toBeVisible();
    await page.waitForLoadState("networkidle");

    const overflow = await page.evaluate(() => {
      const width = document.documentElement.clientWidth;
      const wider = [...document.querySelectorAll<HTMLElement>("body *")]
        .filter((element) => {
          const box = element.getBoundingClientRect();
          if (box.width === 0 || box.right <= width + 1) return false;
          // Inside a container that scrolls on its own, or hidden by one that clips, it does not move the page.
          for (let parent = element.parentElement; parent && parent !== document.body; parent = parent.parentElement) {
            const style = getComputedStyle(parent);
            if (["auto", "scroll", "hidden", "clip"].includes(style.overflowX) && parent.getBoundingClientRect().right <= width + 1) {
              return false;
            }
          }
          return true;
        })
        .slice(0, 5)
        .map((element) => `<${element.tagName.toLowerCase()} class="${element.className.toString().slice(0, 60)}">`);
      return { scroll: document.documentElement.scrollWidth - width, wider };
    });
    expect(overflow.wider, "elements wider than the page").toEqual([]);
    expect(overflow.scroll, "sideways scrolling in pixels").toBeLessThanOrEqual(1);
  });
}

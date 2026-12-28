import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";

const WCAG_TAGS = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"];

async function blockingViolations(page: Page): Promise<string[]> {
  const { violations } = await new AxeBuilder({ page }).withTags(WCAG_TAGS).analyze();
  return violations
    .filter((violation) => violation.impact === "serious" || violation.impact === "critical")
    .map((violation) => `${violation.impact} ${violation.id}: ${violation.help} (${violation.nodes[0]?.target.join(" ")})`);
}

const PAGES = [
  { path: "/", heading: "Website analytics without cookies" },
  { path: "/features", heading: "Features" },
  { path: "/pricing", heading: "Pricing" },
  { path: "/status", heading: "Status" },
  { path: "/imprint", heading: "Imprint" },
  { path: "/terms", heading: "Terms of service" },
  { path: "/privacy", heading: "Privacy policy" },
  { path: "/dpa", heading: "Data processing agreement" },
  { path: "/subprocessors", heading: "Sub-processors" },
  { path: "/support", heading: "Support" },
  { path: "/accessibility", heading: "Accessibility" },
];

for (const { path, heading } of PAGES) {
  test(`${path} renders its heading, the navigation and the legal links without serious axe violations`, async ({
    page,
  }) => {
    const response = await page.goto(path);
    expect(response?.status()).toBe(200);
    await expect(page.getByRole("heading", { level: 1, name: heading })).toBeVisible();
    await expect(page.getByRole("navigation", { name: "Main" }).getByRole("link", { name: "Sign up" })).toBeVisible();
    const footer = page.getByRole("navigation", { name: "Legal and help" });
    for (const name of ["Imprint", "Terms", "Privacy policy", "Data processing agreement", "Sub-processors", "Support", "Accessibility"]) {
      await expect(footer.getByRole("link", { name, exact: true })).toBeVisible();
    }
    expect(await blockingViolations(page), "serious or critical axe violations").toEqual([]);
  });
}

test("links to sign-up and the docs at the configured addresses", async ({ request }) => {
  const signup = await request.get("/signup", { maxRedirects: 0 });
  expect(signup.status()).toBe(307);
  expect(signup.headers().location).toBe("https://app.example.com/login");
  const docs = await request.get("/docs", { maxRedirects: 0 });
  expect(docs.status()).toBe(307);
  expect(docs.headers().location).toBe("https://docs.example.com/");
});

test("shows the plans from the backend", async ({ page }) => {
  await page.goto("/pricing");
  const table = page.getByRole("table", { name: "What each plan includes" });
  await expect(table.getByRole("columnheader", { name: "Early access" })).toBeVisible();
  await expect(table.getByRole("row", { name: /^Team members/ })).toContainText("500");
});

test("shows the plans and prices of paid plans", async ({ page }) => {
  await page.goto("/pricing");
  const table = page.getByRole("table", { name: "Plans and prices" });
  await expect(table.getByRole("columnheader", { name: "Business" })).toBeVisible();
  await expect(table.getByRole("row", { name: /^Price per month/ })).toHaveText(/Free\s*€12\s*€49\s*€149/);
});

test("shows each component's state", async ({ page }) => {
  await page.goto("/status");
  await expect(page.getByRole("status")).toHaveText("All systems operational");
  const components = page.getByRole("list", { name: "Components" });
  for (const name of ["Event collection", "API", "Dashboard"]) {
    await expect(components.getByRole("listitem").filter({ hasText: name })).toContainText("Operational");
  }
  await expect(page.getByText("No incidents reported.")).toBeVisible();
});

test("gives the support address and the honest response times", async ({ page }) => {
  await page.goto("/support");
  await expect(page.getByRole("link", { name: "support@open-metrics.com" })).toHaveAttribute("href", "mailto:support@open-metrics.com");
  const times = page.getByRole("table", { name: "Response times" });
  await expect(times.getByRole("row", { name: /^An outage/ })).toContainText("within 4 working hours");
  await expect(times.getByRole("row", { name: /^Anything else/ })).toContainText("within 2 working days");
  await expect(page.getByRole("main")).toContainText("Support cannot see your analytics unless you allow it.");
});

test("can be used with the keyboard: the skip link first, then a visible focus on every stop", async ({ page }) => {
  await page.goto("/accessibility");
  await page.keyboard.press("Tab");
  const skip = page.getByRole("link", { name: "Skip to main content" });
  await expect(skip).toBeFocused();
  await page.keyboard.press("Enter");
  await expect(page).toHaveURL(/#main$/);

  const missing: string[] = [];
  for (let stop = 0; stop < 60; stop++) {
    await page.keyboard.press("Tab");
    const result = await page.evaluate(() => {
      const element = document.activeElement as HTMLElement | null;
      if (!element || element === document.body || element.dataset.seen) return null;
      element.dataset.seen = "1";
      const style = getComputedStyle(element);
      const visible = (style.outlineStyle !== "none" && parseFloat(style.outlineWidth) > 0) || (style.boxShadow !== "" && style.boxShadow !== "none");
      return { visible, label: (element.textContent ?? "").trim().slice(0, 40) };
    });
    if (result === null) break;
    if (!result.visible) missing.push(result.label);
  }
  expect(missing, "stops without a visible focus").toEqual([]);
});

test("answers an unknown address with a 404 page", async ({ page }) => {
  const response = await page.goto("/no-such-page");
  expect(response?.status()).toBe(404);
  await expect(page.getByRole("heading", { level: 1, name: "Page not found" })).toBeVisible();
});

test("sends the security headers and loads nothing from other sites", async ({ page }) => {
  const requests: string[] = [];
  page.on("request", (request) => requests.push(request.url()));
  const response = await page.goto("/");
  const headers = response?.headers() ?? {};
  expect(headers["content-security-policy"]).toContain("default-src 'self'");
  expect(headers["x-frame-options"]).toBe("DENY");
  expect(headers["strict-transport-security"]).toContain("max-age=");
  expect(headers["set-cookie"]).toBeUndefined();
  const origin = new URL(page.url()).origin;
  expect(requests.filter((url) => !url.startsWith(origin) && !url.startsWith("data:"))).toEqual([]);
});

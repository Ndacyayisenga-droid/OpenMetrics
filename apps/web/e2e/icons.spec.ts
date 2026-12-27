import { expect, test } from "@playwright/test";
import { FIXTURES_SIGNED_OUT_COOKIE } from "../src/lib/auth/mode";

// The app's icons (src/app/favicon.ico, icon.svg and apple-icon.png): the pages link them, and they load without a
// session, so that the sign-in page and the browser's tab show the logo. The proxy lets paths with these extensions
// through without asking for a sign-in (src/proxy.ts).

const icons = [
  { rel: "icon", path: "/favicon.ico", type: "image/x-icon" },
  { rel: "icon", path: "/icon.svg", type: "image/svg+xml" },
  { rel: "apple-touch-icon", path: "/apple-icon.png", type: "image/png" },
];

test("links the favicon, the SVG icon and the Apple touch icon from the sign-in page", async ({
  page,
}) => {
  await page.goto("/login");
  for (const icon of icons) {
    await expect(
      page.locator(`head link[rel="${icon.rel}"][href^="${icon.path}"]`),
      icon.path,
    ).toHaveCount(1);
  }
});

for (const icon of icons) {
  test(`serves ${icon.path} without a session`, async ({
    playwright,
    baseURL,
  }) => {
    // Signed out the way fixture mode knows it (src/lib/auth/mode.ts): a page would now redirect to /login.
    const request = await playwright.request.newContext({
      baseURL,
      extraHTTPHeaders: { cookie: `${FIXTURES_SIGNED_OUT_COOKIE}=1` },
    });
    const response = await request.get(icon.path, { maxRedirects: 0 });
    expect(response.status(), "status").toBe(200);
    expect(response.headers()["content-type"], "content type").toBe(icon.type);
    expect((await response.body()).length, "size").toBeGreaterThan(100);
    await request.dispose();
  });
}

test("still asks for a sign-in on pages when signed out, so the icon checks above are not vacuous", async ({
  playwright,
  baseURL,
}) => {
  const request = await playwright.request.newContext({
    baseURL,
    extraHTTPHeaders: { cookie: `${FIXTURES_SIGNED_OUT_COOKIE}=1` },
  });
  const response = await request.get("/websites", { maxRedirects: 0 });
  expect(response.status(), "status").toBe(307);
  expect(response.headers()["location"], "redirect").toContain("/login");
  await request.dispose();
});

import { expect, test } from "@playwright/test";

// The security headers of the production build (src/lib/security-headers.ts, issue #79). That pages work under the
// policy, with no blocked script or style, is checked by pages.spec.ts, which fails on any console error.

for (const path of ["/login", "/websites"]) {
  test(`sends the Content Security Policy and the other security headers with ${path}`, async ({ request }) => {
    const response = await request.get(path, { maxRedirects: 0 });
    expect(response.status(), "status").toBe(200);
    const headers = response.headers();
    expect(headers["content-security-policy"], "policy").toContain("default-src 'self'");
    expect(headers["content-security-policy"], "policy").toContain("frame-ancestors 'none'");
    expect(headers["content-security-policy"], "policy").toContain("object-src 'none'");
    expect(headers["strict-transport-security"], "HSTS").toBe("max-age=31536000; includeSubDomains");
    expect(headers["x-content-type-options"], "nosniff").toBe("nosniff");
    expect(headers["x-frame-options"], "framing").toBe("DENY");
    expect(headers["referrer-policy"], "referrer policy").toBe("strict-origin-when-cross-origin");
    expect(headers["permissions-policy"], "permissions policy").toContain("camera=()");
    expect(headers["x-powered-by"], "framework banner").toBeUndefined();
  });
}

test("serves the tracking script so that other websites can still load it", async ({ request }) => {
  const response = await request.get("/om.js");
  expect(response.status(), "status").toBe(200);
  const headers = response.headers();
  expect(headers["x-content-type-options"], "nosniff").toBe("nosniff");
  expect(headers["content-type"], "content type").toMatch(/javascript/);
  // A resource policy of same-origin would stop the tracked websites from loading the script.
  expect(headers["cross-origin-resource-policy"], "resource policy").toBeUndefined();
});

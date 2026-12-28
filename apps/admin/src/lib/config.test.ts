import { describe, expect, it } from "vitest";
import { adminApiUrl, fixturesEnabled } from "@/lib/config";

describe("config", () => {
  it("allows fixture mode only without a staff identity provider", () => {
    expect(fixturesEnabled({})).toBe(false);
    expect(fixturesEnabled({ ADMIN_FIXTURES: "enabled" })).toBe(true);
    expect(() => fixturesEnabled({ ADMIN_FIXTURES: "enabled", ADMIN_ZITADEL_ISSUER: "https://staff.test" }))
      .toThrow(/no sign-in/);
  });

  it("reads the Admin API's address without a trailing slash", () => {
    expect(adminApiUrl({})).toBe("http://localhost:8090");
    expect(adminApiUrl({ ADMIN_API_URL: "http://backend:8090/" })).toBe("http://backend:8090");
  });
});

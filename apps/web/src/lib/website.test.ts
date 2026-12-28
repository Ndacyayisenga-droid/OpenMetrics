import { describe, expect, it } from "vitest";
import { websiteUrl } from "@/lib/website";

describe("websiteUrl", () => {
  it("uses WEBSITE_URL without a trailing slash", () => {
    expect(websiteUrl("https://www.staging.open-metrics.com/")).toBe("https://www.staging.open-metrics.com");
    expect(websiteUrl("http://localhost:3200")).toBe("http://localhost:3200");
  });

  it("falls back to open-metrics.com when unset or not an HTTP address", () => {
    expect(websiteUrl(undefined)).toBe("https://open-metrics.com");
    expect(websiteUrl("  ")).toBe("https://open-metrics.com");
    expect(websiteUrl("javascript:alert(1)")).toBe("https://open-metrics.com");
    expect(websiteUrl("not a url")).toBe("https://open-metrics.com");
  });
});

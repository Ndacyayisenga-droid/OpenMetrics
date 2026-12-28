import { describe, expect, it } from "vitest";
import { siteConfig } from "./config";

describe("siteConfig", () => {
  it("uses the public addresses when nothing is set", () => {
    expect(siteConfig({} as NodeJS.ProcessEnv)).toEqual({
      appUrl: "https://app.open-metrics.com",
      docsUrl: "https://docs.open-metrics.com",
      backendUrl: null,
      statusOrigin: null,
      statusApiOrigin: null,
    });
  });

  it("reads the addresses without a trailing slash", () => {
    const config = siteConfig({
      APP_URL: "https://staging.open-metrics.com/",
      DOCS_URL: " https://docs.example.com ",
      BACKEND_URL: "http://backend:8080",
      STATUS_ORIGIN: "https://staging.open-metrics.com//",
    } as unknown as NodeJS.ProcessEnv);
    expect(config).toEqual({
      appUrl: "https://staging.open-metrics.com",
      docsUrl: "https://docs.example.com",
      backendUrl: "http://backend:8080",
      statusOrigin: "https://staging.open-metrics.com",
      statusApiOrigin: "https://staging.open-metrics.com",
    });
  });

  it("checks event collection and the API at their own origin when one is set", () => {
    const config = siteConfig({
      STATUS_ORIGIN: "https://staging.open-metrics.com",
      STATUS_API_ORIGIN: "https://api.staging.open-metrics.com/",
    } as unknown as NodeJS.ProcessEnv);
    expect(config.statusOrigin).toBe("https://staging.open-metrics.com");
    expect(config.statusApiOrigin).toBe("https://api.staging.open-metrics.com");
  });

  it("ignores values that are not web addresses", () => {
    const config = siteConfig({ APP_URL: "javascript:alert(1)", BACKEND_URL: "not a url" } as unknown as NodeJS.ProcessEnv);
    expect(config.appUrl).toBe("https://app.open-metrics.com");
    expect(config.backendUrl).toBeNull();
  });
});

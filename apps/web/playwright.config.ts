import { defineConfig, devices } from "@playwright/test";

/**
 * End-to-end smoke tests (e2e/): every page renders and has no serious or critical axe violations.
 * They run against the production build (`next start`) with the Mock Service Worker handlers
 * (API_MOCKING=enabled), so run `pnpm build` first. See README.md, "Scripts".
 */
const port = Number(process.env.E2E_PORT ?? 3100);

export default defineConfig({
  testDir: "./e2e",
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  retries: 0,
  // At the start of a run every worker opens a page on a cold server, and each page prefetches all
  // sidebar links. A sign-in or sign-out (a server action and a redirect) then waits behind those
  // renders for longer than the default 5 s, although it takes milliseconds on its own.
  expect: { timeout: 15_000 },
  reporter: process.env.CI
    ? [["github"], ["list"], ["html", { open: "never" }]]
    : [["list"], ["html", { open: "never" }]],
  use: {
    baseURL: `http://localhost:${port}`,
    // Not the server's timezone (UTC, below), so server-rendered text that depends on the timezone fails
    // hydration here instead of only in users' browsers.
    timezoneId: "Pacific/Auckland",
    trace: "retain-on-failure",
    screenshot: "only-on-failure",
  },
  projects: [
    { name: "desktop", use: { ...devices["Desktop Chrome"], viewport: { width: 1280, height: 900 } } },
    // The narrowest width the app supports (#7).
    { name: "mobile", use: { ...devices["Pixel 7"], viewport: { width: 375, height: 667 } } },
  ],
  webServer: {
    command: `pnpm exec next start --port ${port}`,
    url: `http://localhost:${port}`,
    // Fixture sign-in even where apps/web/.env.local configures the identity provider.
    // The object storage of the contract's examples, where Settings → Data uploads files to import (e2e/data-settings.spec.ts).
    // JSON log lines, as production and staging write them (src/lib/structured-logs.ts).
    env: {
      API_MOCKING: "enabled",
      AUTH_MOCKING: "enabled",
      TZ: "UTC",
      OBJECT_STORAGE_URL: "https://storage.example.com",
      LOG_FORMAT: "ecs",
    },
    reuseExistingServer: !process.env.CI,
    timeout: 60_000,
  },
});

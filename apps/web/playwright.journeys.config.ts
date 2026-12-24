import { defineConfig, devices } from "@playwright/test";

/**
 * User journeys (journeys/) against the full stack: the production build of the web app signed in with the
 * real Zitadel, the real backend, PostgreSQL and ClickHouse. `pnpm test:journeys` (tools/journeys.mjs) starts
 * all of it on its own ports, runs these tests and stops it again; see README.md, "Scripts".
 */
export default defineConfig({
  testDir: "./journeys",
  // One after the other: every journey signs up its own user, but they share one backend and one Zitadel.
  workers: 1,
  forbidOnly: !!process.env.CI,
  retries: 0,
  // A journey signs up through the hosted login and waits for an event to arrive.
  timeout: 180_000,
  expect: { timeout: 20_000 },
  reporter: process.env.CI
    ? [["github"], ["list"], ["html", { open: "never", outputFolder: "playwright-report-journeys" }]]
    : [["list"], ["html", { open: "never", outputFolder: "playwright-report-journeys" }]],
  outputDir: "test-results-journeys",
  use: {
    baseURL: process.env.JOURNEYS_WEB_URL ?? "http://localhost:3200",
    actionTimeout: 20_000,
    navigationTimeout: 30_000,
    trace: "retain-on-failure",
    screenshot: "only-on-failure",
  },
  projects: [{ name: "desktop", use: { ...devices["Desktop Chrome"], viewport: { width: 1280, height: 900 } } }],
});

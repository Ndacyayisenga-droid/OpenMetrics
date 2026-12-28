import { defineConfig, devices } from "@playwright/test";

/**
 * End-to-end tests (e2e/): every page renders, links where it should and has no serious or critical axe violations.
 * They run against the production build (`next start`, so run `pnpm build` first) with a mock backend
 * (e2e/mock-backend.mjs) for the plans and the status checks.
 */
const port = Number(process.env.E2E_PORT ?? 3210);
const mockPort = Number(process.env.MOCK_PORT ?? 4401);
const mock = `http://localhost:${mockPort}`;

export default defineConfig({
  testDir: "./e2e",
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  retries: 0,
  reporter: process.env.CI ? [["github"], ["list"]] : [["list"]],
  use: {
    baseURL: `http://localhost:${port}`,
    trace: "retain-on-failure",
    screenshot: "only-on-failure",
  },
  projects: [
    { name: "desktop", use: { ...devices["Desktop Chrome"], viewport: { width: 1280, height: 900 } } },
    { name: "mobile", use: { ...devices["Pixel 7"], viewport: { width: 375, height: 667 } } },
  ],
  webServer: [
    {
      command: `node e2e/mock-backend.mjs`,
      url: `${mock}/login`,
      env: { MOCK_PORT: String(mockPort) },
      reuseExistingServer: !process.env.CI,
      timeout: 10_000,
    },
    {
      command: `pnpm exec next start --port ${port}`,
      url: `http://localhost:${port}`,
      env: {
        APP_URL: "https://app.example.com",
        DOCS_URL: "https://docs.example.com",
        BACKEND_URL: mock,
        STATUS_ORIGIN: mock,
      },
      reuseExistingServer: !process.env.CI,
      timeout: 60_000,
    },
  ],
});

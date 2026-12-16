/**
 * Runs once when a Next.js server starts. With API_MOCKING=enabled (set by `pnpm dev` and `pnpm start`,
 * and by the Playwright tests) the data layer answers from the MSW handlers generated from the
 * contract (src/mocks/fetch.ts, chosen in src/lib/data/source.ts). The browser never calls the API
 * itself: pages load their data on the server (docs/ARCHITECTURE.md, section 5.7).
 */
export function register() {
  if (process.env.NEXT_RUNTIME === "nodejs" && process.env.API_MOCKING === "enabled") {
    console.log("API mocking enabled: answering /api/v1 requests from the contract fixtures.");
  }
}

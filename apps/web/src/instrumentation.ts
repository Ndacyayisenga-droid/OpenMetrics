import type { Instrumentation } from "next";

/**
 * Runs once when a Next.js server starts. With API_MOCKING=enabled (set by `pnpm dev` and `pnpm start`,
 * and by the Playwright tests) the data layer answers from the MSW handlers generated from the
 * contract (src/mocks/fetch.ts, chosen in src/lib/data/source.ts). The browser never calls the API
 * itself: pages load their data on the server (docs/ARCHITECTURE.md, section 5.7).
 */
export async function register() {
  // LOG_FORMAT=ecs (production and staging): one JSON object per line, as the backend logs (src/lib/structured-logs.ts).
  if (process.env.NEXT_RUNTIME === "nodejs" && process.env.LOG_FORMAT === "ecs") {
    const { installStructuredLogs } = await import("@/lib/structured-logs");
    installStructuredLogs();
  }
  if (process.env.NEXT_RUNTIME === "nodejs" && process.env.API_MOCKING === "enabled") {
    console.log("API mocking enabled: answering /api/v1 requests from the contract fixtures.");
  }
}

/**
 * Server errors (rendering, route handlers, server actions; the proxy reports its own) go to error tracking without the request's
 * path, headers or IP address (src/lib/error-tracking.ts; off while ERROR_TRACKING_DSN is unset).
 */
export const onRequestError: Instrumentation.onRequestError = async (error, request, context) => {
  if (process.env.NEXT_RUNTIME !== "nodejs") return;
  const { reportRequestError } = await import("@/lib/error-tracking");
  await reportRequestError(error, { method: request.method }, { routePath: context.routePath, routeType: context.routeType });
};

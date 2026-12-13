/**
 * Runs once when a Next.js server starts. With API_MOCKING=enabled (set by `pnpm dev`, `build`
 * and `start` until the backend exists) the server's requests to the API are answered by the MSW
 * handlers generated from the contract. The browser never calls the API itself: pages load their
 * data on the server (docs/ARCHITECTURE.md, section 5.7), so no service worker is needed.
 */
export async function register() {
  if (process.env.NEXT_RUNTIME === "nodejs" && process.env.API_MOCKING === "enabled") {
    const { server, onUnhandledFrame } = await import("@/mocks/node");
    server.listen({ onUnhandledFrame });
    console.log("API mocking enabled: answering /api/v1 requests from the contract fixtures.");
  }
}

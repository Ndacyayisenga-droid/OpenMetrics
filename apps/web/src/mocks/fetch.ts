import { getResponse, type RequestHandler } from "msw";
import { handlers } from "@/mocks/handlers";

let currentHandlers: () => readonly RequestHandler[] = () => handlers;

/**
 * Where `mockFetch` takes its handlers from. The tests point it at the mock server (vitest.setup.ts),
 * so overrides with `server.use(...)` apply; the Next.js server uses the generated handlers. `msw/node`
 * stays out of the app's bundle: bundled for production, it fails reading a file next to itself.
 */
export function setMockHandlerSource(source: () => readonly RequestHandler[]): void {
  currentHandlers = source;
}

/**
 * A `fetch` for the API client that answers from the MSW handlers directly, with API_MOCKING=enabled.
 *
 * The client is handed this `fetch` instead of relying on MSW's patch of `globalThis.fetch`: `next dev`
 * puts its own `fetch` back when it reloads server code after an edit, and from then on requests went
 * to the real backend, which answers a request without a token with 401.
 */
export async function mockFetch(request: Request): Promise<Response> {
  const response = await getResponse([...currentHandlers()], request);
  // `HttpResponse.error()` stands for a network error, which `fetch` throws.
  if (response?.type === "error") throw new TypeError("fetch failed");
  if (response) return response;
  const { pathname } = new URL(request.url);
  throw new Error(`API mocking: no handler for ${request.method} ${pathname}`);
}

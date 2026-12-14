import { getResponse } from "msw";
import { handlers } from "@/mocks/handlers";

/**
 * A `fetch` for the API client that answers from the MSW handlers directly, with API_MOCKING=enabled.
 *
 * The client is handed this `fetch` instead of relying on MSW's patch of `globalThis.fetch`: `next dev`
 * puts its own `fetch` back when it reloads server code after an edit, and from then on requests went
 * to the real backend, which answers a request without a token with 401.
 */
export async function mockFetch(request: Request): Promise<Response> {
  const response = await getResponse(handlers, request);
  if (response) return response;
  const { pathname } = new URL(request.url);
  throw new Error(`API mocking: no handler for ${request.method} ${pathname}`);
}

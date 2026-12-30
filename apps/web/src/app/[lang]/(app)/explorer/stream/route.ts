import { backendUrl } from "@/lib/api/backend";
import { getAccessToken } from "@/lib/auth/session";
import { filterQuery } from "@/lib/explorer-filters";
import { streamQuery } from "@/lib/explorer-stream";

// The Explorer's live stream (docs/ARCHITECTURE.md, D1): the browser opens an EventSource here, and this route opens
// the backend's `events/stream` with the signed-in user's access token and passes the server-sent events through, so
// the token never reaches the browser. The proxy (src/proxy.ts) has already checked the session. With
// API_MOCKING=enabled a generated stream answers instead (src/mocks/explorer-stream.ts).

const STREAM_HEADERS = {
  "Content-Type": "text/event-stream; charset=utf-8",
  "Cache-Control": "no-store",
  // Reverse proxies must pass each message on at once instead of buffering the response.
  "X-Accel-Buffering": "no",
};

/** An answer without a stream; EventSource does not read it, it only stops. */
function refusal(status: number, retryAfter?: string | null): Response {
  return new Response(null, { status, headers: { "Cache-Control": "no-store", ...(retryAfter ? { "Retry-After": retryAfter } : {}) } });
}

export async function GET(request: Request): Promise<Response> {
  const query = streamQuery(new URL(request.url));
  if (!query) return refusal(400);

  if (process.env.API_MOCKING === "enabled") {
    const { mockExplorerStream } = await import("@/mocks/explorer-stream");
    return new Response(mockExplorerStream(query, request.signal), { headers: STREAM_HEADERS });
  }

  const token = await getAccessToken();
  if (!token) return refusal(401);

  const upstream = new URL(`/api/v1/sites/${query.site}/events/stream`, backendUrl());
  if (query.environment) upstream.searchParams.set("environment", query.environment);
  if (query.eventName) upstream.searchParams.set("event_name", query.eventName);
  for (const [name, value] of Object.entries(filterQuery(query.filters, { window: false }))) upstream.searchParams.set(name, value);

  let response: Response;
  try {
    response = await fetch(upstream, {
      headers: { Authorization: `Bearer ${token}`, Accept: "text/event-stream" },
      cache: "no-store",
      signal: request.signal,
    });
  } catch (error) {
    if (request.signal.aborted) return refusal(499);
    console.error(`Backend GET /api/v1/sites/{site_id}/events/stream failed: ${error instanceof Error ? error.message : String(error)}`);
    return refusal(502);
  }
  if (!response.ok || !response.body) {
    const line = `Backend GET /api/v1/sites/{site_id}/events/stream → ${response.status}`;
    if (response.status >= 500) console.error(line);
    else console.warn(line);
    await response.body?.cancel();
    return refusal(response.status >= 400 ? response.status : 502, response.headers.get("Retry-After"));
  }
  return new Response(response.body, { headers: STREAM_HEADERS });
}

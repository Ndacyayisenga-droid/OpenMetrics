import { BROWSER_LIMITS, errorTrackingEnabled, parseBrowserReport, reportBrowserError } from "@/lib/error-tracking";

// Browser errors of the dashboard (src/lib/browser-errors.ts posts them here). This server sends them to error
// tracking, so the error tracker never sees the dashboard user's address (src/lib/error-tracking.ts). The proxy
// (src/proxy.ts) has already checked the session and that the request comes from this site.

/** The largest body accepted: the longest fields of a report, with room for JSON escapes. */
const MAX_BODY_BYTES = 2 * (BROWSER_LIMITS.type + BROWSER_LIMITS.message + BROWSER_LIMITS.stack) + 1_024;

function answer(status: number): Response {
  return new Response(null, { status, headers: { "Cache-Control": "no-store" } });
}

export async function POST(request: Request): Promise<Response> {
  if (!errorTrackingEnabled()) return answer(204);
  const declared = Number(request.headers.get("content-length") ?? "0");
  if (declared > MAX_BODY_BYTES) return answer(413);
  const text = await request.text();
  if (new TextEncoder().encode(text).length > MAX_BODY_BYTES) return answer(413);
  let body: unknown;
  try {
    body = JSON.parse(text);
  } catch {
    return answer(400);
  }
  const report = parseBrowserReport(body);
  if (!report) return answer(400);
  await reportBrowserError(report);
  return answer(204);
}

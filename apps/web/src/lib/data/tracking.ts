import "server-only";

import { connection } from "next/server";
import { backendUrl } from "@/lib/api/backend";
import { toTrackingResponse, type TrackingResponse } from "@/lib/playground";

/** Headers of the user's request that the tracking endpoint reads as the browser's own. */
export interface ForwardedHeaders {
  userAgent: string | null;
  forwardedFor: string | null;
}

/** The longest the playground waits for the tracking endpoint (milliseconds). */
export const TRACKING_TIMEOUT_MS = 10_000;

/**
 * Sends a request body to the tracking endpoint `POST /t/v1/events` with a tracking key, as a browser does, and returns
 * its answer: the real pipeline, so a rejected event has the same reason code as from any other client. The call comes
 * from this server, so it carries no Origin and only the events' URLs are checked; the user's User-Agent goes along (bot
 * detection) and so does X-Forwarded-For, which the backend reads only from a trusted proxy (ClientAddresses), so the
 * rate limit and location are the user's where the web app is one. With API_MOCKING=enabled the mock answers
 * (src/mocks/tracking.ts).
 */
export async function postTrackingRequest(key: string, body: string, forwarded: ForwardedHeaders): Promise<TrackingResponse> {
  await connection();
  const mocking = process.env.API_MOCKING === "enabled";
  const send = mocking ? (await import("@/mocks/fetch")).mockFetch : fetch;
  const headers = new Headers({ "Content-Type": "application/json", "X-OM-Key": key });
  if (forwarded.userAgent) headers.set("User-Agent", forwarded.userAgent);
  if (forwarded.forwardedFor) headers.set("X-Forwarded-For", forwarded.forwardedFor);
  const request = new Request(`${mocking ? "http://api.mock" : backendUrl()}/t/v1/events`, {
    method: "POST",
    headers,
    body,
    signal: AbortSignal.timeout(TRACKING_TIMEOUT_MS),
  });
  const response = await send(request);
  const json: unknown = await response.json().catch(() => undefined);
  return toTrackingResponse(response.status, json);
}

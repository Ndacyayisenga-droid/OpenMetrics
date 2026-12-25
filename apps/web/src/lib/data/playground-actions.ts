"use server";

import { headers } from "next/headers";
import { unstable_rethrow } from "next/navigation";
import { getDataSource } from "@/lib/data/source";
import { postTrackingRequest } from "@/lib/data/tracking";
import type { MessageKey } from "@/lib/messages";
import { TEST_EVENT_NAME, type TrackingResponse } from "@/lib/playground";
import { DEFAULT_ENVIRONMENT } from "@/lib/search-params";
import { uuidv7 } from "@/lib/uuidv7";

// Server actions of the testing playground and the Event Explorer's test event. They run on the server with the user's
// session: the tracking key comes from the API for a site the user can read, never from the browser.

export type SendResult = { ok: true; response: TrackingResponse } | { ok: false; error: MessageKey };

/** Sends a tracking request body, as written, to an environment of a site (production when null). */
export async function sendPlaygroundRequest(siteId: string, environment: string | null, body: string): Promise<SendResult> {
  try {
    const keys = await (await getDataSource()).listTrackingKeys(siteId);
    const key = keys.find((candidate) => candidate.environment === (environment ?? DEFAULT_ENVIRONMENT))?.key;
    if (!key) return { ok: false, error: "playground.noKey" };
    const incoming = await headers();
    const response = await postTrackingRequest(key, body, {
      userAgent: incoming.get("user-agent"),
      forwardedFor: incoming.get("x-forwarded-for"),
    });
    return { ok: true, response };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, error: "playground.sendFailed" };
  }
}

/** Sends one test event (`test_event`) to an environment, through the same pipeline as every other event. */
export async function sendTestEvent(siteId: string, environment: string | null): Promise<SendResult> {
  const body = JSON.stringify({ events: [{ event_id: uuidv7(), name: TEST_EVENT_NAME, properties: { source: "event_explorer" } }] });
  return sendPlaygroundRequest(siteId, environment, body);
}

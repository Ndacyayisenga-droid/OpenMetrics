"use server";

import { ApiError } from "@openmetrics/api-client";
import { revalidatePath } from "next/cache";
import { unstable_rethrow } from "next/navigation";
import { keepsIdempotencyKey } from "@/lib/data/idempotency";
import { getDataSource } from "@/lib/data/source";
import type { MessageKey } from "@/lib/messages";

// Server action of the traffic spike flags. Like src/lib/data/annotation-actions.ts it runs on the server with the
// user's session, src/proxy.ts refuses cross-site writes before it runs, and it sends the caller's Idempotency-Key,
// so a double click or a retry requests the deletion once.

export type SpikeDeletionResult =
  | { ok: true }
  | {
      ok: false;
      error: MessageKey;
      /** Whether the next attempt may reuse the Idempotency-Key; otherwise it needs a new one (`keepsIdempotencyKey`). */
      keepKey: boolean;
    };

/** Requests the deletion of an environment's events of one local date, the flagged day. */
export async function deleteSpikeDay(
  siteId: string,
  environment: string,
  date: string,
  idempotencyKey: string,
): Promise<SpikeDeletionResult> {
  try {
    await (await getDataSource()).createDeletionRequest(siteId, { environment, from: date, to: date }, idempotencyKey);
    revalidatePath("/", "layout");
    return { ok: true };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, error: failure(error), keepKey: keepsIdempotencyKey(error) };
  }
}

function failure(error: unknown): MessageKey {
  if (!(error instanceof ApiError)) return "spikes.deleteFailed";
  switch (error.code) {
    case "forbidden":
      return "spikes.deleteForbidden";
    case "conflict":
      // The site already has 20 data deletions in progress.
      return "spikes.deleteConflict";
    case "not_found":
      return "spikes.deleteNotFound";
    case "idempotency_key_in_use":
      return "websitesPage.stillProcessing";
    default:
      return "spikes.deleteFailed";
  }
}

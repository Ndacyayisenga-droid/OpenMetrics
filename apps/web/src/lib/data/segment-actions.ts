"use server";

import { ApiError } from "@openmetrics/api-client";
import { revalidatePath } from "next/cache";
import { unstable_rethrow } from "next/navigation";
import { keepsIdempotencyKey } from "@/lib/data/idempotency";
import { getDataSource } from "@/lib/data/source";
import type { MessageKey } from "@/lib/messages";

// Server actions for the filter bar's saved segments. Like src/lib/data/site-settings-actions.ts they run on the
// server with the user's session, src/proxy.ts refuses cross-site writes before they run, and every write sends the
// caller's Idempotency-Key, so a double click or a retry applies it once.

export type SegmentResult =
  | { ok: true }
  | {
      ok: false;
      error: MessageKey;
      /** Whether the next attempt may reuse the Idempotency-Key; otherwise it needs a new one (`keepsIdempotencyKey`). */
      keepKey: boolean;
    };

/** Saves the filters under a name. */
export async function saveSegment(
  siteId: string,
  name: string,
  filters: string[],
  idempotencyKey: string,
): Promise<SegmentResult> {
  return run("segments.saveFailed", async (source) => {
    await source.createSegment(siteId, { name, filters }, idempotencyKey);
  });
}

/** Deletes a segment; viewers may delete only the ones they saved. */
export async function deleteSegment(siteId: string, segmentId: string, idempotencyKey: string): Promise<SegmentResult> {
  return run("segments.deleteFailed", async (source) => {
    await source.deleteSegment(siteId, segmentId, idempotencyKey);
  });
}

async function run(
  failed: MessageKey,
  write: (source: Awaited<ReturnType<typeof getDataSource>>) => Promise<void>,
): Promise<SegmentResult> {
  try {
    await write(await getDataSource());
    revalidatePath("/", "layout");
    return { ok: true };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, error: failure(error, failed), keepKey: keepsIdempotencyKey(error) };
  }
}

function failure(error: unknown, failed: MessageKey): MessageKey {
  if (!(error instanceof ApiError)) return failed;
  switch (error.code) {
    case "conflict":
      // The site has a segment with this name, or already has 50.
      return "segments.conflict";
    case "forbidden":
      return "segments.forbidden";
    case "not_found":
      return "segments.notFound";
    case "validation_failed":
      return error.problem?.errors?.some(({ pointer }) => pointer === "/name") ? "segments.nameInvalid" : failed;
    case "idempotency_key_in_use":
      return "websitesPage.stillProcessing";
    default:
      return failed;
  }
}

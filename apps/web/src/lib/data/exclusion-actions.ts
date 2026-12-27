"use server";

import { ApiError } from "@openmetrics/api-client";
import { revalidatePath } from "next/cache";
import { unstable_rethrow } from "next/navigation";
import { keepsIdempotencyKey } from "@/lib/data/idempotency";
import { getDataSource } from "@/lib/data/source";
import type { MessageKey } from "@/lib/messages";

// Server action of the Exclusions card on a website's settings page. Like src/lib/data/site-settings-actions.ts it
// runs on the server with the user's session, src/proxy.ts refuses cross-site writes before it runs, and it sends the
// caller's Idempotency-Key, so a double click or a retry applies the change once.

export interface ExclusionsUpdate {
  excluded_paths?: string[];
  excluded_ip_ranges?: string[];
}

export type ExclusionsResult =
  | { ok: true; paths: string[]; ranges: string[] }
  | {
      ok: false;
      /** The positions (from 0) of the entries the API refused, per list. */
      invalid: { paths: number[]; ranges: number[] };
      error?: MessageKey;
      /** Whether the next attempt may reuse the Idempotency-Key; otherwise it needs a new one (`keepsIdempotencyKey`). */
      keepKey: boolean;
    };

/** Replaces the website's excluded paths, excluded IP ranges or both; returns them as stored (ranges normalized). */
export async function updateExclusions(
  siteId: string,
  update: ExclusionsUpdate,
  idempotencyKey: string,
): Promise<ExclusionsResult> {
  try {
    const privacy = await (await getDataSource()).updateSitePrivacy(siteId, update, idempotencyKey);
    revalidatePath("/", "layout");
    return { ok: true, paths: privacy.excluded_paths, ranges: privacy.excluded_ip_ranges };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, ...failure(error), keepKey: keepsIdempotencyKey(error) };
  }
}

const NONE = { paths: [], ranges: [] };

function failure(error: unknown): { invalid: { paths: number[]; ranges: number[] }; error?: MessageKey } {
  if (!(error instanceof ApiError)) return { invalid: NONE, error: "exclusions.saveFailed" };
  switch (error.code) {
    case "forbidden":
      return { invalid: NONE, error: "siteSettings.forbidden" };
    case "not_found":
      return { invalid: NONE, error: "siteSettings.notFound" };
    case "idempotency_key_in_use":
      return { invalid: NONE, error: "websitesPage.stillProcessing" };
    case "validation_failed": {
      const invalid: { paths: number[]; ranges: number[] } = { paths: [], ranges: [] };
      for (const { pointer } of error.problem?.errors ?? []) {
        const match = /^\/excluded_(paths|ip_ranges)\/(\d+)$/.exec(pointer);
        if (match) invalid[match[1] === "paths" ? "paths" : "ranges"].push(Number(match[2]));
      }
      return invalid.paths.length || invalid.ranges.length ? { invalid } : { invalid, error: "exclusions.invalid" };
    }
    default:
      return { invalid: NONE, error: "exclusions.saveFailed" };
  }
}

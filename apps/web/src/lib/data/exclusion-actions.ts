"use server";

import { ApiError, type Schemas } from "@openmetrics/api-client";
import { revalidatePath } from "next/cache";
import { unstable_rethrow } from "next/navigation";
import { keepsIdempotencyKey } from "@/lib/data/idempotency";
import { getDataSource } from "@/lib/data/source";
import type { MessageKey } from "@/lib/messages";

// Server actions of the Exclusions, Do-Not-Track and Location precision cards on a website's settings page. Like src/lib/data/site-settings-actions.ts it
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

export type RespectDntResult = { ok: true; respectDnt: boolean } | { ok: false; error: MessageKey; keepKey: boolean };

/** Turns honouring Do-Not-Track and Global Privacy Control (feature T11) on or off; returns the setting as stored. */
export async function updateRespectDnt(siteId: string, respectDnt: boolean, idempotencyKey: string): Promise<RespectDntResult> {
  try {
    const privacy = await (await getDataSource()).updateSitePrivacy(siteId, { respect_dnt: respectDnt }, idempotencyKey);
    revalidatePath("/", "layout");
    return { ok: true, respectDnt: privacy.respect_dnt };
  } catch (error) {
    unstable_rethrow(error);
    // The refusals that are not about the exclusions keep their message; the rest read as this setting's failure.
    const { error: message } = failure(error);
    const general = message === undefined || message.startsWith("exclusions.");
    return { ok: false, error: general ? "dnt.saveFailed" : message, keepKey: keepsIdempotencyKey(error) };
  }
}

export type LocationPrecision = Schemas["LocationPrecision"];

export type LocationPrecisionResult =
  | { ok: true; precision: LocationPrecision }
  | { ok: false; error: MessageKey; keepKey: boolean };

/** Changes how precisely visitors' locations are stored (feature P8); returns the precision as stored. */
export async function updateLocationPrecision(
  siteId: string,
  precision: LocationPrecision,
  idempotencyKey: string,
): Promise<LocationPrecisionResult> {
  try {
    const privacy = await (await getDataSource()).updateSitePrivacy(siteId, { location_precision: precision }, idempotencyKey);
    revalidatePath("/", "layout");
    return { ok: true, precision: privacy.location_precision };
  } catch (error) {
    unstable_rethrow(error);
    const { error: message } = failure(error);
    const general = message === undefined || message.startsWith("exclusions.");
    return { ok: false, error: general ? "locationPrecision.saveFailed" : message, keepKey: keepsIdempotencyKey(error) };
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

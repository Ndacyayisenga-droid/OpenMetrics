"use server";

import { ApiError } from "@openmetrics/api-client";
import { unstable_rethrow } from "next/navigation";
import { getDataSource } from "@/lib/data/source";
import type { MessageKey } from "@/lib/messages";

// Server action of /terms, called only from pages of this origin (see site-actions.ts).

export type AcceptTermsResult = { ok: true } | { ok: false; error: MessageKey };

/** Records that the user accepted the version of the terms of service the page showed (`POST /api/v1/me/terms`). */
export async function acceptTerms(version: string): Promise<AcceptTermsResult> {
  if (version.trim() === "" || version.length > 40) return { ok: false, error: "terms.failed" };
  try {
    await (await getDataSource()).acceptTerms(version);
  } catch (error) {
    unstable_rethrow(error);
    // The terms changed while the page was open, or the service requires none any more.
    if (error instanceof ApiError && error.code === "conflict") return { ok: false, error: "terms.outdated" };
    return { ok: false, error: "terms.failed" };
  }
  return { ok: true };
}

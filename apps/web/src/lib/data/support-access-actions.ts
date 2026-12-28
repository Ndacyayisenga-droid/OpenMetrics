"use server";

import type { Schemas } from "@openmetrics/api-client";
import { ApiError } from "@openmetrics/api-client";
import { revalidatePath } from "next/cache";
import { unstable_rethrow } from "next/navigation";
import { keepsIdempotencyKey } from "@/lib/data/idempotency";
import { getDataSource } from "@/lib/data/source";
import type { MessageKey } from "@/lib/messages";

// Server actions of support access (Settings → General): owners grant staff read-only access and revoke it.

export type SupportResult<T> = { ok: true; value: T } | { ok: false; error: MessageKey; keepKey: boolean };

const ID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** Grants access to one site (`siteId`) or every site (`null`) for a number of hours. */
export async function grantSupportAccess(
  organizationId: string,
  input: { siteId: string | null; hours: number; note: string },
  idempotencyKey: string,
): Promise<SupportResult<Schemas["SupportGrant"]>> {
  if (!ID.test(organizationId) || (input.siteId !== null && !ID.test(input.siteId))) {
    return { ok: false, error: "support.grantFailed", keepKey: false };
  }
  if (!Number.isInteger(input.hours) || input.hours < 1 || input.hours > 168) {
    return { ok: false, error: "support.grantFailed", keepKey: false };
  }
  const note = input.note.trim();
  try {
    const grant = await (await getDataSource()).createSupportGrant(
      organizationId,
      { site_id: input.siteId, hours: input.hours, note: note === "" ? null : note.slice(0, 500) },
      idempotencyKey,
    );
    revalidatePath("/settings");
    return { ok: true, value: grant };
  } catch (error) {
    unstable_rethrow(error);
    if (error instanceof ApiError && error.code === "idempotency_key_in_use") {
      return { ok: false, error: "websitesPage.stillProcessing", keepKey: true };
    }
    if (error instanceof ApiError && error.code === "forbidden") {
      return { ok: false, error: "support.ownersOnly", keepKey: false };
    }
    return { ok: false, error: "support.grantFailed", keepKey: keepsIdempotencyKey(error) };
  }
}

/** Ends a grant at once. */
export async function revokeSupportAccess(
  organizationId: string,
  grantId: string,
  idempotencyKey: string,
): Promise<SupportResult<Schemas["SupportGrant"]>> {
  if (!ID.test(organizationId) || !ID.test(grantId)) return { ok: false, error: "support.revokeFailed", keepKey: false };
  try {
    const grant = await (await getDataSource()).revokeSupportGrant(organizationId, grantId, idempotencyKey);
    revalidatePath("/settings");
    return { ok: true, value: grant };
  } catch (error) {
    unstable_rethrow(error);
    if (error instanceof ApiError && error.code === "idempotency_key_in_use") {
      return { ok: false, error: "websitesPage.stillProcessing", keepKey: true };
    }
    return { ok: false, error: "support.revokeFailed", keepKey: keepsIdempotencyKey(error) };
  }
}

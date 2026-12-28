"use server";

import type { Schemas } from "@openmetrics/api-client";
import { ApiError } from "@openmetrics/api-client";
import { revalidatePath } from "next/cache";
import { unstable_rethrow } from "next/navigation";
import { keepsIdempotencyKey } from "@/lib/data/idempotency";
import { getDataSource } from "@/lib/data/source";
import type { MessageKey } from "@/lib/messages";

// Server actions of the security settings (Settings → General): requiring two-factor authentication in an
// organization, and signing out the user's sessions at the identity provider.

export type SecurityResult<T = undefined> = { ok: true; value: T } | { ok: false; error: MessageKey; keepKey: boolean };

const SESSION_ID = /^[A-Za-z0-9_-]{1,100}$/;

/** Turns the organization's two-factor requirement on or off; for its owners. */
export async function setMfaRequirement(
  organizationId: string,
  requireMfa: boolean,
  idempotencyKey: string,
): Promise<SecurityResult<Schemas["Organization"]>> {
  try {
    const organization = await (await getDataSource()).updateOrganization(organizationId, { require_mfa: requireMfa }, idempotencyKey);
    revalidatePath("/", "layout");
    return { ok: true, value: organization };
  } catch (error) {
    unstable_rethrow(error);
    if (error instanceof ApiError && error.code === "conflict") {
      // The detail tells the two refusals apart; it is the API's text, so only its meaning is used here.
      const unavailable = /cannot check/i.test(error.problem?.detail ?? "");
      return { ok: false, error: unavailable ? "security.mfaUnavailable" : "security.mfaOwnMissing", keepKey: false };
    }
    if (error instanceof ApiError && error.code === "idempotency_key_in_use") {
      return { ok: false, error: "websitesPage.stillProcessing", keepKey: true };
    }
    return { ok: false, error: "security.mfaFailed", keepKey: keepsIdempotencyKey(error) };
  }
}

/** Signs out one of the user's other sessions. */
export async function endSession(sessionId: string, idempotencyKey: string): Promise<SecurityResult> {
  if (!SESSION_ID.test(sessionId)) return { ok: false, error: "security.endFailed", keepKey: false };
  try {
    await (await getDataSource()).endSession(sessionId, idempotencyKey);
    revalidatePath("/settings");
    return { ok: true, value: undefined };
  } catch (error) {
    unstable_rethrow(error);
    // Gone already, for example signed out elsewhere: the list is refreshed either way.
    if (error instanceof ApiError && error.code === "not_found") {
      revalidatePath("/settings");
      return { ok: true, value: undefined };
    }
    return { ok: false, error: "security.endFailed", keepKey: keepsIdempotencyKey(error) };
  }
}

/**
 * Signs out every session of the user except this browser's, which the page names: it is the user's own session, so
 * naming another one only keeps that one signed in instead.
 */
export async function endOtherSessions(currentSessionId: string | undefined, idempotencyKey: string): Promise<SecurityResult> {
  const keep = currentSessionId && SESSION_ID.test(currentSessionId) ? currentSessionId : undefined;
  try {
    await (await getDataSource()).endSessions(keep, idempotencyKey);
    revalidatePath("/settings");
    return { ok: true, value: undefined };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, error: "security.endFailed", keepKey: keepsIdempotencyKey(error) };
  }
}

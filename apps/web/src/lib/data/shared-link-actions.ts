"use server";

import type { Schemas } from "@openmetrics/api-client";
import { ApiError } from "@openmetrics/api-client";
import { revalidatePath } from "next/cache";
import { cookies } from "next/headers";
import { unstable_rethrow } from "next/navigation";
import { keepsIdempotencyKey } from "@/lib/data/idempotency";
import { getDataSource, getPublicDataSource } from "@/lib/data/source";
import type { MessageKey } from "@/lib/messages";
import { GRANT_COOKIE, SHARE_TOKEN, sharePath } from "@/lib/shared-dashboard";

// Server actions for shared dashboard links. Creating and revoking run with the user's session (Settings → Sharing),
// and send the caller's Idempotency-Key. Unlocking runs for anyone with the link (/share/{token}): it sends the
// password once, without a session, and keeps the grant of the answer in an HTTP-only cookie scoped to the link's
// page, so the password itself is never stored.

export type SharedLinkWriteResult<T = undefined> =
  | { ok: true; value: T }
  | {
      ok: false;
      error: MessageKey;
      /** Whether the problem is the name, so the form can mark it. */
      nameField?: boolean;
      /** Whether the next attempt may reuse the Idempotency-Key (`keepsIdempotencyKey`). */
      keepKey: boolean;
    };

/** Creates a shared link and returns its token, which is shown once. */
export async function createSharedLink(
  siteId: string,
  input: Schemas["SharedLinkInput"],
  idempotencyKey: string,
): Promise<SharedLinkWriteResult<{ token: string }>> {
  try {
    const created = await (await getDataSource()).createSharedLink(siteId, input, idempotencyKey);
    revalidatePath("/", "layout");
    return { ok: true, value: { token: created.token } };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, ...failure(error, "sharing.createFailed"), keepKey: keepsIdempotencyKey(error) };
  }
}

/** Revokes a shared link; it stops working at once. */
export async function revokeSharedLink(
  siteId: string,
  linkId: string,
  idempotencyKey: string,
): Promise<SharedLinkWriteResult> {
  try {
    await (await getDataSource()).revokeSharedLink(siteId, linkId, idempotencyKey);
    revalidatePath("/", "layout");
    return { ok: true, value: undefined };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, ...failure(error, "sharing.revokeFailed"), keepKey: keepsIdempotencyKey(error) };
  }
}

export type UnlockResult = { ok: true } | { ok: false; error: MessageKey };

/** Checks a shared link's password and keeps the grant of the answer for the link's page. */
export async function unlockSharedDashboard(token: string, password: string): Promise<UnlockResult> {
  if (!SHARE_TOKEN.test(token)) return { ok: false, error: "share.gone" };
  if (!password) return { ok: false, error: "share.passwordRequired" };
  try {
    const answer = await (await getPublicDataSource()).viewSharedDashboard({ token, password: password.slice(0, 128) });
    if (answer.grant) {
      (await cookies()).set(GRANT_COOKIE, answer.grant, {
        path: sharePath(token),
        httpOnly: true,
        sameSite: "lax",
        secure: process.env.NODE_ENV === "production",
        ...(answer.grant_expires_at && { expires: new Date(answer.grant_expires_at) }),
      });
    }
    return { ok: true };
  } catch (error) {
    unstable_rethrow(error);
    if (error instanceof ApiError) {
      if (error.status === 403) return { ok: false, error: "share.passwordWrong" };
      if (error.status === 429) return { ok: false, error: "share.limited" };
      if (error.status === 404) return { ok: false, error: "share.gone" };
    }
    return { ok: false, error: "share.failed" };
  }
}

function failure(error: unknown, failed: MessageKey): { error: MessageKey; nameField?: boolean } {
  if (!(error instanceof ApiError)) return { error: failed };
  switch (error.code) {
    case "conflict":
      return { error: "sharing.limit" };
    case "forbidden":
      return { error: "sharing.forbidden" };
    case "not_found":
      return { error: "sharing.notFound" };
    case "validation_failed": {
      const pointers = error.problem?.errors?.map(({ pointer }) => pointer) ?? [];
      if (pointers.includes("/name")) return { error: "sharing.nameInvalid", nameField: true };
      if (pointers.includes("/expires_at")) return { error: "sharing.expiryInvalid" };
      if (pointers.includes("/password")) return { error: "sharing.passwordInvalid" };
      return { error: "sharing.invalid" };
    }
    case "idempotency_key_in_use":
      return { error: "websitesPage.stillProcessing" };
    default:
      return { error: failed };
  }
}

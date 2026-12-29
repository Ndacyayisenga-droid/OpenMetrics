"use server";

import { ApiError } from "@openmetrics/api-client";
import { unstable_rethrow } from "next/navigation";
import { logout } from "@/lib/auth/actions";
import { keepsIdempotencyKey } from "@/lib/data/idempotency";
import { getDataSource } from "@/lib/data/source";
import type { MessageKey } from "@/lib/messages";

// Server action of Settings → General, called only from pages of this origin (see site-actions.ts).

export type DeleteAccountResult = { ok: true } | { ok: false; error: MessageKey; keepKey: boolean };

/**
 * Requests the deletion of the signed-in user's account, then signs the user out: the backend blocks the account
 * at once, so the session is of no use any more. Signing out redirects, so in the app it returns only when the
 * deletion was refused.
 */
export async function deleteAccount(idempotencyKey: string): Promise<DeleteAccountResult> {
  try {
    await (await getDataSource()).deleteMe(idempotencyKey);
  } catch (error) {
    unstable_rethrow(error);
    // Already blocked, for example deleted in another tab: sign out as after a deletion.
    if (!(error instanceof ApiError && error.code === "account_disabled")) {
      return { ok: false, error: deleteFailure(error), keepKey: keepsIdempotencyKey(error) };
    }
  }
  await logout();
  return { ok: true };
}

function deleteFailure(error: unknown): MessageKey {
  if (error instanceof ApiError && error.code === "conflict") return "settingsPage.deleteAccountConflict";
  if (error instanceof ApiError && error.code === "subscription_active") return "settingsPage.deleteAccountSubscription";
  if (error instanceof ApiError && error.code === "idempotency_key_in_use") return "websitesPage.stillProcessing";
  return "settingsPage.deleteAccountFailed";
}

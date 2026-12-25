"use server";

import { ApiError, type Schemas } from "@openmetrics/api-client";
import { revalidatePath } from "next/cache";
import { unstable_rethrow } from "next/navigation";
import { keepsIdempotencyKey } from "@/lib/data/idempotency";
import { getDataSource } from "@/lib/data/source";
import type { MessageKey } from "@/lib/messages";

// Server actions for the API keys panel of the API & SDKs page. They run on the server with the user's session, and
// src/proxy.ts refuses cross-site writes before they run. Creating and rotating return the key's secret to the
// browser once and never log or store it; the API takes no Idempotency-Key for them, since replaying the response
// would mean storing the secret. Revoking sends the caller's Idempotency-Key.

export type ApiKeyScope = Schemas["ApiKeyScope"];

/** The form field an error belongs to. */
export type ApiKeyField = "name" | "scopes";

export type ApiKeyFailure = {
  ok: false;
  error: MessageKey;
  /** The field to mark as invalid, if the error is about one. */
  field?: ApiKeyField;
};

/** A created or rotated key with its secret, which the browser shows once. */
export type ApiKeySecretResult = { ok: true; key: Schemas["ApiKey"]; secret: string } | ApiKeyFailure;

export type RevokeResult =
  | { ok: true }
  | (ApiKeyFailure & {
      /** Whether the next attempt may reuse the Idempotency-Key; otherwise it needs a new one (`keepsIdempotencyKey`). */
      keepKey: boolean;
    });

/** Creates a key with a name and its scopes. */
export async function createApiKey(organizationId: string, name: string, scopes: ApiKeyScope[]): Promise<ApiKeySecretResult> {
  return withSecret("apiKeys.createFailed", (source) => source.createApiKey(organizationId, { name: name.trim(), scopes }));
}

/** Replaces a key's secret; the previous one keeps working for `graceHours`. */
export async function rotateApiKey(organizationId: string, keyId: string, graceHours: number): Promise<ApiKeySecretResult> {
  return withSecret("apiKeys.rotateFailed", (source) => source.rotateApiKey(organizationId, keyId, graceHours));
}

/** Revokes a key at once. */
export async function revokeApiKey(organizationId: string, keyId: string, idempotencyKey: string): Promise<RevokeResult> {
  try {
    await (await getDataSource()).revokeApiKey(organizationId, keyId, idempotencyKey);
    revalidatePath("/developers");
    return { ok: true };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, ...failure(error, "apiKeys.revokeFailed"), keepKey: keepsIdempotencyKey(error) };
  }
}

async function withSecret(
  failed: MessageKey,
  write: (source: Awaited<ReturnType<typeof getDataSource>>) => Promise<Schemas["ApiKeySecret"]>,
): Promise<ApiKeySecretResult> {
  try {
    const { api_key, secret } = await write(await getDataSource());
    revalidatePath("/developers");
    return { ok: true, key: api_key, secret };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, ...failure(error, failed) };
  }
}

function failure(error: unknown, failed: MessageKey): { error: MessageKey; field?: ApiKeyField } {
  if (!(error instanceof ApiError)) return { error: failed };
  switch (error.code) {
    case "conflict":
      // The organization already has 50 keys.
      return { error: "apiKeys.conflict" };
    case "forbidden":
      return { error: "apiKeys.forbidden" };
    case "not_found":
      return { error: "apiKeys.notFound" };
    case "validation_failed": {
      const pointers = error.problem?.errors?.map(({ pointer }) => pointer) ?? [];
      if (pointers.includes("/name")) return { error: "apiKeys.nameInvalid", field: "name" };
      if (pointers.some((pointer) => pointer.startsWith("/scopes"))) return { error: "apiKeys.scopesInvalid", field: "scopes" };
      return { error: failed };
    }
    case "idempotency_key_in_use":
      return { error: "websitesPage.stillProcessing" };
    default:
      return { error: failed };
  }
}

"use server";

import { ApiError } from "@openmetrics/api-client";
import { revalidatePath } from "next/cache";
import { unstable_rethrow } from "next/navigation";
import { keepsIdempotencyKey } from "@/lib/data/idempotency";
import { getDataSource } from "@/lib/data/source";
import type { EnvironmentValidation } from "@/lib/data/types";
import type { MessageKey } from "@/lib/messages";
import { toPropertyInputs, type SchemaDraft } from "@/lib/schema-draft";

// Server actions of the Event Schemas pages. Like src/lib/data/goal-actions.ts they run on the server with the user's
// session, src/proxy.ts refuses cross-site writes before they run, and every write sends the caller's
// Idempotency-Key, so a double click or a retry applies it once. The API checks everything again.

export type SchemaResult =
  | { ok: true; eventName: string; version: number }
  | {
      ok: false;
      error: MessageKey;
      /** Whether the next attempt may reuse the Idempotency-Key (`keepsIdempotencyKey`). */
      keepKey: boolean;
    };

/** Creates a schema from the draft, or adds a version to the schema of `existing`. */
export async function saveSchema(
  siteId: string,
  existing: string | null,
  draft: SchemaDraft,
  idempotencyKey: string,
): Promise<SchemaResult> {
  const description = draft.description.trim();
  const body = { ...(description ? { description } : {}), properties: toPropertyInputs(draft.properties) };
  try {
    const source = await getDataSource();
    const saved = existing
      ? await source.updateEventSchema(siteId, existing, body, idempotencyKey)
      : await source.createEventSchema(siteId, { event_name: draft.eventName.trim(), ...body }, idempotencyKey);
    revalidatePath("/schemas", "layout");
    return { ok: true, eventName: saved.event_name, version: saved.version };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, error: failure(error, "schemas.saveFailed"), keepKey: keepsIdempotencyKey(error) };
  }
}

/** Deletes a schema with all its versions. */
export async function deleteSchema(siteId: string, eventName: string, idempotencyKey: string): Promise<SchemaResult> {
  try {
    await (await getDataSource()).deleteEventSchema(siteId, eventName, idempotencyKey);
    revalidatePath("/schemas", "layout");
    return { ok: true, eventName, version: 0 };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, error: failure(error, "schemas.deleteFailed"), keepKey: keepsIdempotencyKey(error) };
  }
}

/** Sets how an environment's events are checked. */
export async function setValidationMode(
  siteId: string,
  environment: string,
  mode: EnvironmentValidation["validationMode"],
  idempotencyKey: string,
): Promise<{ ok: true } | { ok: false; error: MessageKey; keepKey: boolean }> {
  try {
    await (await getDataSource()).updateEnvironment(siteId, environment, mode, idempotencyKey);
    revalidatePath("/schemas", "layout");
    return { ok: true };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, error: failure(error, "schemas.modeFailed"), keepKey: keepsIdempotencyKey(error) };
  }
}

function failure(error: unknown, failed: MessageKey): MessageKey {
  if (!(error instanceof ApiError)) return failed;
  switch (error.code) {
    case "conflict":
      return "schemas.conflict";
    case "forbidden":
      return "schemas.forbidden";
    case "not_found":
      return "schemas.notFound";
    case "validation_failed":
      return "schemas.invalid";
    case "idempotency_key_in_use":
      return "websitesPage.stillProcessing";
    default:
      return failed;
  }
}

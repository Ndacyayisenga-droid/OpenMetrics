"use server";

import { ApiError } from "@openmetrics/api-client";
import { revalidatePath } from "next/cache";
import { unstable_rethrow } from "next/navigation";
import { keepsIdempotencyKey } from "@/lib/data/idempotency";
import { getCurrentOrganization } from "@/lib/data/sites";
import { getDataSource } from "@/lib/data/source";
import type { MessageKey } from "@/lib/messages";

// Server actions for the Websites page. Next.js accepts them only from pages of this origin, and
// src/proxy.ts refuses cross-site writes before they run (src/lib/csrf.ts). The browser never sees the
// access token: the backend is called here, with the user's session.

export interface AddWebsiteInput {
  name: string;
  hostname: string;
  timezone: string;
  /** The same key for a repeated submit of the same input, so the site is created once (contract, "Idempotency"). */
  idempotencyKey: string;
}

export type AddWebsiteField = "name" | "hostname" | "timezone";

export type AddWebsiteResult =
  | { ok: true; siteId: string }
  | {
      ok: false;
      fieldErrors: Partial<Record<AddWebsiteField, MessageKey>>;
      error?: MessageKey;
      /** Whether the next attempt may reuse the Idempotency-Key; otherwise it needs a new one (`keepsIdempotencyKey`). */
      keepKey: boolean;
    };

export type RemoveWebsiteResult = { ok: true } | { ok: false; error: MessageKey; keepKey: boolean };

/** Creates a site with one hostname in the user's organization. */
export async function addWebsite(input: AddWebsiteInput): Promise<AddWebsiteResult> {
  try {
    const organization = await getCurrentOrganization();
    // Nothing was sent, so the key is still unused.
    if (!organization) return { ok: false, fieldErrors: {}, error: "websitesPage.addFailed", keepKey: true };
    const site = await (await getDataSource()).createSite(
      organization.id,
      { name: input.name, timezone: input.timezone, hostnames: [input.hostname] },
      input.idempotencyKey,
    );
    revalidatePath("/", "layout");
    return { ok: true, siteId: site.id };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, ...addFailure(error), keepKey: keepsIdempotencyKey(error) };
  }
}

/** Requests the deletion of a site. Only owners may; the site disappears from every page at once. */
export async function removeWebsite(siteId: string, idempotencyKey: string): Promise<RemoveWebsiteResult> {
  try {
    await (await getDataSource()).deleteSite(siteId, idempotencyKey);
    revalidatePath("/", "layout");
    return { ok: true };
  } catch (error) {
    unstable_rethrow(error);
    const keepKey = keepsIdempotencyKey(error);
    if (error instanceof ApiError && error.code === "forbidden") return { ok: false, error: "websitesPage.removeForbidden", keepKey };
    if (error instanceof ApiError && error.code === "idempotency_key_in_use") {
      return { ok: false, error: "websitesPage.stillProcessing", keepKey };
    }
    // Already gone, for example removed in another tab: show the current list.
    if (error instanceof ApiError && error.code === "not_found") {
      revalidatePath("/", "layout");
      return { ok: true };
    }
    return { ok: false, error: "websitesPage.removeFailed", keepKey };
  }
}

const POINTER_FIELDS: Record<string, AddWebsiteField> = { "/name": "name", "/timezone": "timezone", "/hostnames/0": "hostname" };

const FIELD_MESSAGES: Record<AddWebsiteField, MessageKey> = {
  name: "websitesPage.nameInvalid",
  hostname: "websitesPage.domainInvalid",
  timezone: "websitesPage.timezoneInvalid",
};

/** The messages for a failed create: per field where the API names one, otherwise for the form. */
function addFailure(error: unknown): { fieldErrors: Partial<Record<AddWebsiteField, MessageKey>>; error?: MessageKey } {
  if (!(error instanceof ApiError)) return { fieldErrors: {}, error: "websitesPage.addFailed" };
  if (error.code === "idempotency_key_in_use") return { fieldErrors: {}, error: "websitesPage.stillProcessing" };
  if (error.code === "conflict") return { fieldErrors: { hostname: "websitesPage.domainExists" } };
  if (error.code === "forbidden") return { fieldErrors: {}, error: "websitesPage.addForbidden" };
  if (error.code === "validation_failed") {
    const fieldErrors: Partial<Record<AddWebsiteField, MessageKey>> = {};
    for (const { pointer } of error.problem?.errors ?? []) {
      const field = POINTER_FIELDS[pointer];
      if (field) fieldErrors[field] = FIELD_MESSAGES[field];
    }
    return Object.keys(fieldErrors).length ? { fieldErrors } : { fieldErrors: {}, error: "websitesPage.addInvalid" };
  }
  return { fieldErrors: {}, error: "websitesPage.addFailed" };
}

"use server";

import type { Schemas } from "@openmetrics/api-client";
import { ApiError } from "@openmetrics/api-client";
import { revalidatePath } from "next/cache";
import { cookies } from "next/headers";
import { unstable_rethrow } from "next/navigation";
import { keepsIdempotencyKey } from "@/lib/data/idempotency";
import { getDataSource } from "@/lib/data/source";
import type { MessageKey } from "@/lib/messages";
import { ORGANIZATION_COOKIE, organizationCookieOptions } from "@/lib/organization-cookie";

// Server actions of the organization switcher. The chosen organization is kept in an HTTP-only cookie
// (src/lib/organization-cookie.ts), which getCurrentOrganization reads on every request.

export type OrganizationResult<T = undefined> =
  | { ok: true; value: T }
  | { ok: false; error: MessageKey; nameField?: boolean; keepKey: boolean };

/** Shows another of the user's organizations from now on; refused for one the user is not a member of. */
export async function selectOrganization(organizationId: string): Promise<OrganizationResult> {
  try {
    const organizations = await (await getDataSource()).listOrganizations();
    if (!organizations.some((organization) => organization.id === organizationId)) {
      return { ok: false, error: "organizations.notFound", keepKey: false };
    }
    await choose(organizationId);
    return { ok: true, value: undefined };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, error: "organizations.switchFailed", keepKey: true };
  }
}

/** Creates an organization owned by the user and shows it. */
export async function createOrganization(
  name: string,
  idempotencyKey: string,
): Promise<OrganizationResult<Schemas["Organization"]>> {
  const trimmed = name.trim();
  if (!trimmed || trimmed.length > 100) return { ok: false, error: "organizations.nameInvalid", nameField: true, keepKey: true };
  try {
    const organization = await (await getDataSource()).createOrganization({ name: trimmed }, idempotencyKey);
    await choose(organization.id);
    return { ok: true, value: organization };
  } catch (error) {
    unstable_rethrow(error);
    if (error instanceof ApiError) {
      if (error.code === "conflict") return { ok: false, error: "organizations.limit", keepKey: false };
      if (error.code === "validation_failed") return { ok: false, error: "organizations.nameInvalid", nameField: true, keepKey: false };
      if (error.code === "idempotency_key_in_use") return { ok: false, error: "websitesPage.stillProcessing", keepKey: true };
    }
    return { ok: false, error: "organizations.createFailed", keepKey: keepsIdempotencyKey(error) };
  }
}

/** Renames an organization; the backend refuses it for anyone but an owner. */
export async function renameOrganization(
  organizationId: string,
  name: string,
  idempotencyKey: string,
): Promise<OrganizationResult<Schemas["Organization"]>> {
  const trimmed = name.trim();
  if (!trimmed || trimmed.length > 100) return { ok: false, error: "organizations.nameInvalid", nameField: true, keepKey: true };
  try {
    const organization = await (await getDataSource()).updateOrganization(organizationId, { name: trimmed }, idempotencyKey);
    revalidatePath("/", "layout");
    return { ok: true, value: organization };
  } catch (error) {
    unstable_rethrow(error);
    if (error instanceof ApiError) {
      if (error.code === "validation_failed") return { ok: false, error: "organizations.nameInvalid", nameField: true, keepKey: false };
      if (error.code === "forbidden") return { ok: false, error: "organizations.renameForbidden", keepKey: false };
      if (error.code === "idempotency_key_in_use") return { ok: false, error: "websitesPage.stillProcessing", keepKey: true };
    }
    return { ok: false, error: "organizations.renameFailed", keepKey: keepsIdempotencyKey(error) };
  }
}

/**
 * Deletes an organization; the backend refuses it for anyone but an owner, for the user's only organization and while
 * a subscription renews. The organization chosen in this browser falls back to the first remaining one.
 */
export async function deleteOrganization(organizationId: string, idempotencyKey: string): Promise<OrganizationResult> {
  try {
    await (await getDataSource()).deleteOrganization(organizationId, idempotencyKey);
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, error: deleteFailure(error), keepKey: keepsIdempotencyKey(error) };
  }
  const jar = await cookies();
  if (jar.get(ORGANIZATION_COOKIE)?.value === organizationId) jar.delete(ORGANIZATION_COOKIE);
  revalidatePath("/", "layout");
  return { ok: true, value: undefined };
}

function deleteFailure(error: unknown): MessageKey {
  if (error instanceof ApiError) {
    if (error.code === "conflict") return "organizations.deleteOnly";
    if (error.code === "subscription_active") return "organizations.deleteSubscription";
    if (error.code === "forbidden") return "organizations.deleteForbidden";
    if (error.code === "idempotency_key_in_use") return "websitesPage.stillProcessing";
  }
  return "organizations.deleteFailed";
}

async function choose(organizationId: string): Promise<void> {
  (await cookies()).set(ORGANIZATION_COOKIE, organizationId, organizationCookieOptions());
  revalidatePath("/", "layout");
}

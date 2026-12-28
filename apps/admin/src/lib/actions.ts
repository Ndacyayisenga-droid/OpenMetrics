"use server";
/**
 * The console's changes, as server actions. Each calls the Admin API with the staff member's own token, which checks
 * the role and records the call with its reason; nothing is decided here that the API does not check again.
 */
import { revalidatePath } from "next/cache";
import { adminApi, describeProblem } from "@/lib/api";
import { FEATURES, ABUSE_CATEGORIES } from "@/lib/types";

export type ActionState = { ok: boolean; message: string } | null;

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const DAY = /^\d{4}-\d{2}-\d{2}$/;

const text = (form: FormData, name: string) => String(form.get(name) ?? "").trim();

function organizationPath(organizationId: string): string {
  if (!UUID.test(organizationId)) throw new Error("Not an organization ID.");
  return `/internal/admin/v1/organizations/${organizationId}`;
}

/** Gives a plan or a limit until a day. */
export async function createOverride(_state: ActionState, form: FormData): Promise<ActionState> {
  const organizationId = text(form, "organization_id");
  const kind = text(form, "kind");
  const reason = text(form, "reason");
  const endsOn = text(form, "ends_on");
  if (reason.length < 3) return { ok: false, message: "Give a reason, for example the ticket." };
  if (!DAY.test(endsOn)) return { ok: false, message: "Choose the day the override ends." };
  let body: Record<string, unknown>;
  if (kind === "plan") {
    body = { plan_id: text(form, "plan_id"), ends_on: endsOn, reason };
  } else {
    const feature = text(form, "feature");
    if (!(FEATURES as readonly string[]).includes(feature)) return { ok: false, message: "Choose a feature." };
    const raw = text(form, "quantity");
    if (raw !== "" && !/^\d+$/.test(raw)) return { ok: false, message: "The limit is a whole number, or empty for none." };
    body = { feature, quantity: raw === "" ? null : Number(raw), ends_on: endsOn, reason };
  }
  const result = await adminApi("POST", `${organizationPath(organizationId)}/overrides`, body);
  if (!result.ok) return { ok: false, message: describeProblem(result.problem) };
  revalidatePath(`/organizations/${organizationId}`);
  return { ok: true, message: "Override given." };
}

/** Ends an override today. */
export async function revokeOverride(_state: ActionState, form: FormData): Promise<ActionState> {
  const organizationId = text(form, "organization_id");
  const overrideId = text(form, "override_id");
  const reason = text(form, "reason");
  if (!UUID.test(overrideId)) return { ok: false, message: "Not an override." };
  if (reason.length < 3) return { ok: false, message: "Give a reason." };
  const result = await adminApi("POST", `${organizationPath(organizationId)}/overrides/${overrideId}/revoke`,
    { reason });
  if (!result.ok) return { ok: false, message: describeProblem(result.problem) };
  revalidatePath(`/organizations/${organizationId}`);
  return { ok: true, message: "Override revoked." };
}

/** Flags suspected abuse. */
export async function createAbuseFlag(_state: ActionState, form: FormData): Promise<ActionState> {
  const organizationId = text(form, "organization_id");
  const category = text(form, "category");
  const note = text(form, "note");
  if (!(ABUSE_CATEGORIES as string[]).includes(category)) return { ok: false, message: "Choose a category." };
  if (note.length < 3) return { ok: false, message: "Note what was seen, for example the ticket." };
  const result = await adminApi("POST", `${organizationPath(organizationId)}/abuse-flags`, { category, note });
  if (!result.ok) return { ok: false, message: describeProblem(result.problem) };
  revalidatePath(`/organizations/${organizationId}`);
  return { ok: true, message: "Flagged." };
}

/** Resolves an abuse flag. */
export async function resolveAbuseFlag(_state: ActionState, form: FormData): Promise<ActionState> {
  const organizationId = text(form, "organization_id");
  const flagId = text(form, "flag_id");
  const reason = text(form, "reason");
  if (!UUID.test(flagId)) return { ok: false, message: "Not a flag." };
  if (reason.length < 3) return { ok: false, message: "Say how it was resolved." };
  const result = await adminApi("POST", `${organizationPath(organizationId)}/abuse-flags/${flagId}/resolve`,
    { reason });
  if (!result.ok) return { ok: false, message: describeProblem(result.problem) };
  revalidatePath(`/organizations/${organizationId}`);
  return { ok: true, message: "Resolved." };
}

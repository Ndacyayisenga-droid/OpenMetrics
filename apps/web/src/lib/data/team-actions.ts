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

// Server actions for Settings → Team and the invitation page (/invitations/accept). They run with the user's session
// and send the caller's Idempotency-Key. The invitation token comes from the link's URL fragment, which browsers never
// send to a server, and is passed to the backend in request bodies only.

export type TeamWriteResult<T = undefined> =
  | { ok: true; value: T }
  | {
      ok: false;
      error: MessageKey;
      /** Whether the problem is the email address, so the form can mark it. */
      emailField?: boolean;
      /** Whether the next attempt may reuse the Idempotency-Key (`keepsIdempotencyKey`). */
      keepKey: boolean;
    };

/** The form of an invitation token (contracts/openapi.yaml, `InvitationToken`; the backend's are 43 characters). */
const TOKEN = /^[A-Za-z0-9_-]{20,100}$/;

/** Invites an address with a role; the backend emails the link. */
export async function inviteMember(
  organizationId: string,
  invitation: Schemas["InvitationCreate"],
  idempotencyKey: string,
): Promise<TeamWriteResult<Schemas["Invitation"]>> {
  return write(() => getDataSource().then((source) => source.createInvitation(organizationId, invitation, idempotencyKey)), {
    failed: "team.inviteFailed",
    conflict: "team.inviteConflict",
  });
}

/** Sends an invitation again with a new link. */
export async function resendInvitation(
  organizationId: string,
  invitationId: string,
  idempotencyKey: string,
): Promise<TeamWriteResult<Schemas["Invitation"]>> {
  return write(() => getDataSource().then((source) => source.resendInvitation(organizationId, invitationId, idempotencyKey)), {
    failed: "team.resendFailed",
  });
}

/** Ends an invitation. */
export async function revokeInvitation(
  organizationId: string,
  invitationId: string,
  idempotencyKey: string,
): Promise<TeamWriteResult> {
  return write(
    () => getDataSource().then((source) => source.revokeInvitation(organizationId, invitationId, idempotencyKey)).then(() => undefined),
    { failed: "team.revokeFailed" },
  );
}

/** Gives a member another role. */
export async function changeMemberRole(
  organizationId: string,
  userId: string,
  role: Schemas["Role"],
  idempotencyKey: string,
): Promise<TeamWriteResult<Schemas["Member"]>> {
  return write(() => getDataSource().then((source) => source.updateMember(organizationId, userId, role, idempotencyKey)), {
    failed: "team.roleFailed",
    conflict: "team.lastOwner",
  });
}

/** Removes a member. */
export async function removeMember(organizationId: string, userId: string, idempotencyKey: string): Promise<TeamWriteResult> {
  return write(() => getDataSource().then((source) => source.removeMember(organizationId, userId, idempotencyKey)).then(() => undefined), {
    failed: "team.removeFailed",
    conflict: "team.lastOwner",
  });
}

/** Ends the caller's membership. */
export async function leaveOrganization(organizationId: string, idempotencyKey: string): Promise<TeamWriteResult> {
  return write(async () => {
    await (await getDataSource()).leaveOrganization(organizationId, idempotencyKey);
    // Back to the user's first organization.
    (await cookies()).delete(ORGANIZATION_COOKIE);
    return undefined;
  }, {
    failed: "team.leaveFailed",
    conflict: "team.lastOwner",
  });
}

export type InvitationResult<T> = { ok: true; value: T } | { ok: false; error: MessageKey; keepKey: boolean };

/** What an invitation link offers, for the signed-in user. */
export async function describeInvitation(token: string): Promise<InvitationResult<Schemas["InvitationPreview"]>> {
  if (!TOKEN.test(token)) return { ok: false, error: "invitation.unknown", keepKey: false };
  try {
    return { ok: true, value: await (await getDataSource()).describeInvitation(token) };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, error: invitationFailure(error), keepKey: keepsIdempotencyKey(error) };
  }
}

/** Accepts an invitation as the signed-in user and returns the organization joined. */
export async function acceptInvitation(
  token: string,
  idempotencyKey: string,
): Promise<InvitationResult<Schemas["Organization"]>> {
  if (!TOKEN.test(token)) return { ok: false, error: "invitation.unknown", keepKey: false };
  try {
    const organization = await (await getDataSource()).acceptInvitation(token, idempotencyKey);
    // The app shows the organization just joined.
    (await cookies()).set(ORGANIZATION_COOKIE, organization.id, organizationCookieOptions());
    revalidatePath("/", "layout");
    return { ok: true, value: organization };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, error: invitationFailure(error), keepKey: keepsIdempotencyKey(error) };
  }
}

async function write<T>(
  call: () => Promise<T>,
  messages: { failed: MessageKey; conflict?: MessageKey },
): Promise<TeamWriteResult<T>> {
  try {
    const value = await call();
    revalidatePath("/", "layout");
    return { ok: true, value };
  } catch (error) {
    unstable_rethrow(error);
    return { ok: false, ...failure(error, messages), keepKey: keepsIdempotencyKey(error) };
  }
}

function failure(
  error: unknown,
  messages: { failed: MessageKey; conflict?: MessageKey },
): { error: MessageKey; emailField?: boolean } {
  if (!(error instanceof ApiError)) return { error: messages.failed };
  switch (error.code) {
    case "conflict":
      return { error: messages.conflict ?? messages.failed };
    case "forbidden":
      return { error: "team.forbidden" };
    case "not_found":
      return { error: "team.notFound" };
    case "validation_failed": {
      const pointers = error.problem?.errors?.map(({ pointer }) => pointer) ?? [];
      if (pointers.includes("/email")) return { error: "team.emailInvalid", emailField: true };
      return { error: "team.invalid" };
    }
    case "service_unavailable":
      return { error: "team.providerUnavailable" };
    case "idempotency_key_in_use":
      return { error: "websitesPage.stillProcessing" };
    default:
      return { error: messages.failed };
  }
}

function invitationFailure(error: unknown): MessageKey {
  if (!(error instanceof ApiError)) return "invitation.failed";
  if (error.status === 404 || error.status === 400 || error.status === 422) return "invitation.unknown";
  if (error.status === 403) return "invitation.otherAddress";
  if (error.status === 409) return "invitation.alreadyMember";
  if (error.code === "idempotency_key_in_use") return "websitesPage.stillProcessing";
  return "invitation.failed";
}

import "server-only";

import type { Schemas } from "@openmetrics/api-client";
import { ApiError } from "@openmetrics/api-client";
import { getDataSource } from "@/lib/data/source";

/** What Settings → Team shows: the members to everyone, the open invitations to owners and admins. */
export type Team = {
  organizationId: string;
  organizationName: string;
  /** The caller's role in the organization. */
  role: Schemas["Role"];
  /** The caller's user ID, to mark their own row. */
  userId: string;
  /** The members; `null` when they could not be loaded. */
  members: Schemas["Member"][] | null;
  /** The open invitations for owners and admins; `null` when they could not be loaded or the caller may not see them. */
  invitations: Schemas["Invitation"][] | null;
};

/**
 * The team of an organization for Settings → Team. A list the backend cannot read (a server error) is `null`, so the
 * tab says so and the other tabs still show; other failures, such as an expired session, fail the page.
 */
export async function getTeam(organization: Schemas["Organization"], canManageMembers: boolean): Promise<Team> {
  const source = await getDataSource();
  const [me, members, invitations] = await Promise.all([
    source.getMe(),
    orNull(source.listMembers(organization.id)),
    canManageMembers ? orNull(source.listInvitations(organization.id)) : null,
  ]);
  return {
    organizationId: organization.id,
    organizationName: organization.name,
    role: organization.role,
    userId: me.id,
    members,
    invitations,
  };
}

async function orNull<T>(load: Promise<T>): Promise<T | null> {
  try {
    return await load;
  } catch (error) {
    if (error instanceof ApiError && error.status >= 500) return null;
    throw error;
  }
}

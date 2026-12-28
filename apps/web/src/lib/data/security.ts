import "server-only";

import type { Schemas } from "@openmetrics/api-client";
import { ApiError } from "@openmetrics/api-client";
import { getSessionId } from "@/lib/auth/session";
import { getDataSource } from "@/lib/data/source";

/** What the security settings show: the organization's two-factor requirement and the user's sessions. */
export type Security = {
  /** The current organization, or undefined without one. */
  organization?: { id: string; name: string; requireMfa: boolean; canManage: boolean };
  /** The user's sessions, most recently used first; `null` when they cannot be shown (no admin access, or an error). */
  sessions: Schemas["Session"][] | null;
  /** This browser's session at the identity provider, to mark it; undefined when unknown. */
  currentSessionId?: string;
};

/**
 * The security settings of Settings → General. Sessions the backend cannot list (503 without admin access to the
 * identity provider, or another server error) are `null`, so the card says so and the rest of the page still shows;
 * other failures, such as an expired session, fail the page.
 */
export async function getSecurity(organization: Schemas["Organization"] | undefined): Promise<Security> {
  const source = await getDataSource();
  const [sessions, currentSessionId] = await Promise.all([
    source.listSessions().catch((error: unknown) => {
      if (error instanceof ApiError && error.status >= 500) return null;
      throw error;
    }),
    getSessionId(),
  ]);
  return {
    organization: organization && {
      id: organization.id,
      name: organization.name,
      requireMfa: organization.require_mfa,
      canManage: organization.role === "owner",
    },
    sessions,
    currentSessionId,
  };
}

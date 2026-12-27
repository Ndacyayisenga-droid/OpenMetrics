import type { Schemas } from "@openmetrics/api-client";

/**
 * What the caller's role in the organization lets them change (contracts/openapi.yaml, "Authorization"). The web app
 * hides or disables what the role cannot do; the API refuses it anyway. Roles this app does not know count as viewers,
 * as the contract asks.
 */
export type RoleAccess = {
  /** Change goals, funnels and report schedules, and reports, segments and annotations other members saved. */
  canEditAnalysis: boolean;
  /** Change sites, their settings, keys, event schemas and sharing; read the audit log; export, import and delete data. */
  canManageSite: boolean;
  /** Manage the organization itself: its members, and removing websites. */
  canManageOrganization: boolean;
};

const EDITING_ROLES: readonly string[] = ["owner", "admin", "editor"] satisfies Schemas["Role"][];
const MANAGING_ROLES: readonly string[] = ["owner", "admin"] satisfies Schemas["Role"][];

/** The access of a role, from the organization's `role`; no organization or an unknown role gives a viewer's. */
export function roleAccess(role: string | null | undefined): RoleAccess {
  return {
    canEditAnalysis: EDITING_ROLES.includes(role ?? ""),
    canManageSite: MANAGING_ROLES.includes(role ?? ""),
    canManageOrganization: role === "owner",
  };
}

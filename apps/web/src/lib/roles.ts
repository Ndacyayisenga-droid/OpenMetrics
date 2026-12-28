import type { Schemas } from "@openmetrics/api-client";
import { t, type MessageKey } from "@/lib/messages";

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
  /** Invite people, change members' roles up to their own, and remove members. */
  canManageMembers: boolean;
  /** Manage the organization itself: its owners, and removing websites. */
  canManageOrganization: boolean;
};

const EDITING_ROLES: readonly string[] = ["owner", "admin", "editor"] satisfies Schemas["Role"][];
const MANAGING_ROLES: readonly string[] = ["owner", "admin"] satisfies Schemas["Role"][];

/** The access of a role, from the organization's `role`; no organization or an unknown role gives a viewer's. */
export function roleAccess(role: string | null | undefined): RoleAccess {
  return {
    canEditAnalysis: EDITING_ROLES.includes(role ?? ""),
    canManageSite: MANAGING_ROLES.includes(role ?? ""),
    canManageMembers: MANAGING_ROLES.includes(role ?? ""),
    canManageOrganization: role === "owner",
  };
}

/** The roles from the most to the least access (contracts/openapi.yaml, `Role`). */
export const ROLES: readonly Schemas["Role"][] = ["owner", "admin", "editor", "viewer"];

/**
 * The roles someone with `role` may give or invite: their own and those below it (the API's
 * `OrganizationRole.includes`). Nothing for a role this app does not know.
 */
export function assignableRoles(role: string | null | undefined): Schemas["Role"][] {
  const rank = ROLES.indexOf(role as Schemas["Role"]);
  return rank < 0 ? [] : ROLES.slice(rank);
}

const ROLE_LABELS: Record<Schemas["Role"], MessageKey> = {
  owner: "team.role.owner",
  admin: "team.role.admin",
  editor: "team.role.editor",
  viewer: "team.role.viewer",
};

/** A role in words, for example "Editor"; a role this app does not know as it is. */
export const roleLabel = (role: string): string =>
  role in ROLE_LABELS ? t(ROLE_LABELS[role as Schemas["Role"]]) : role;

/** The Admin API's types (contracts/admin-openapi.yaml), as the console uses them. */

export type StaffRole = "support" | "admin";

export interface StaffMember {
  subject: string;
  email: string | null;
  name: string | null;
  roles: StaffRole[];
}

export interface PlanRef {
  id: string;
  name: string;
}

export interface OrganizationSummary {
  id: string;
  name: string;
  created_at: string;
  plan: PlanRef;
  members: number;
  sites: number;
  open_abuse_flags: number;
}

export interface Entitlement {
  feature: string;
  quantity: number | null;
}

export interface PlanOverride {
  id: string;
  plan_id: string | null;
  feature: string | null;
  quantity: number | null;
  starts_on: string;
  ends_on: string;
  reason: string;
  created_by: string;
  created_at: string;
  revoked_by: string | null;
  revoked_at: string | null;
  active: boolean;
}

export type AbuseCategory = "spam" | "fraud" | "illegal_content" | "payment" | "other";

export interface AbuseFlag {
  id: string;
  category: AbuseCategory;
  note: string;
  created_by: string;
  created_at: string;
  resolved_by: string | null;
  resolved_at: string | null;
  resolution: string | null;
}

export interface OrganizationDetail {
  id: string;
  name: string;
  created_at: string;
  require_mfa: boolean;
  members: {
    user_id: string;
    email: string;
    display_name: string | null;
    role: "owner" | "admin" | "editor" | "viewer";
    joined_at: string;
    disabled: boolean;
    /** The account's deletion while it can still be cancelled; null otherwise. */
    account_deletion: { request_id: string; requested_at: string; cancellable_until: string } | null;
  }[];
  sites: { id: string; name: string; status: "active" | "deleting"; created_at: string; hostnames: string[] }[];
  plan: PlanRef & { entitlements: Entitlement[]; subscription_plan: PlanRef; overridden: boolean };
  quotas: {
    scope: "production" | "non_production";
    state: "normal" | "soft" | "grace" | "hard";
    events: number;
    allowance: number | null;
    period_starts_on: string;
    period_ends_on: string;
    grace_ends_at: string | null;
  }[];
  overrides: PlanOverride[];
  abuse_flags: AbuseFlag[];
  /** The customer's support access grants in force, newest first. */
  support_grants: SupportGrant[];
  /** At most 50 suspensions, those in force first. */
  suspensions: Suspension[];
}

export interface SupportGrant {
  id: string;
  /** The site staff may see; null for every site. */
  site_id: string | null;
  note: string | null;
  created_at: string;
  expires_at: string;
}

export interface Suspension {
  id: string;
  /** The suspended site; null for every site of the organization. */
  site_id: string | null;
  reason: string;
  notice: string;
  abuse_flag_id: string | null;
  created_by: string;
  created_at: string;
  lifted_by: string | null;
  lifted_at: string | null;
  lift_reason: string | null;
  active: boolean;
}

export type SupportRange = "today" | "7d" | "30d" | "90d";

export const SUPPORT_RANGES: SupportRange[] = ["today", "7d", "30d", "90d"];

export interface SupportOverview {
  site_id: string;
  from: string;
  to: string;
  grant_id: string;
  grant_expires_at: string;
  visitors: number;
  visits: number;
  pageviews: number;
  bounce_rate: number | null;
  visit_duration: number | null;
  breakdowns: { dimension: "channel" | "source" | "page" | "country" | "device";
    rows: { value: string; visitors: number; pageviews: number }[] }[];
}

export interface AdminPlan {
  id: string;
  name: string;
  default: boolean;
  entitlements: Entitlement[];
}

export interface AuditEntry {
  id: string;
  at: string;
  staff_email: string | null;
  method: string;
  path: string;
  status: number;
  action: string | null;
  target_type: string | null;
  target_id: string | null;
  reason: string | null;
}

/** A problem details body (contracts/problem-details.schema.json), the parts the console shows. */
export interface Problem {
  status: number;
  code: string;
  detail?: string;
  errors?: { pointer: string; code: string; detail?: string }[];
}

/** The features an override can change (the plans module's Feature). */
export const FEATURES = [
  "events",
  "non_production_events",
  "team_members",
  "api_keys",
  "shared_links",
  "require_mfa",
] as const;

export const ABUSE_CATEGORIES: AbuseCategory[] = ["spam", "fraud", "illegal_content", "payment", "other"];

/**
 * The Admin API in fixture mode (src/lib/config.ts): an organization like the contract's example, held in memory so
 * the forms work, answered as the backend would. Never used with a staff identity provider configured.
 */
import type {
  AbuseFlag,
  AdminPlan,
  AuditEntry,
  OrganizationDetail,
  PlanOverride,
  StaffMember,
  SupportOverview,
  Suspension,
} from "@/lib/types";

const ORGANIZATION = "01936f3e-1b2c-7d4e-8f5a-6b7c8d9e0f10";
const SHOP = "01936f3e-2c3d-7e4f-9a0b-1c2d3e4f5a01";
const BLOG = "01936f3e-2c3d-7e4f-9a0b-1c2d3e4f5a02";
const GRANT = "01937d40-5f6a-7b7c-8d8e-9f0a1b2c3d40";
const ACCOUNT_DELETION = "01937d40-5f6a-7b8c-9d0e-1f2a3b4c5d40";

export const FIXTURE_STAFF: StaffMember = {
  subject: "301234567890123456",
  email: "grace@staff.open-metrics.com",
  name: "Grace Admin",
  roles: ["admin"],
};

const PLANS: AdminPlan[] = [
  {
    id: "early_access",
    name: "Early access",
    default: true,
    entitlements: [
      { feature: "events", quantity: null },
      { feature: "team_members", quantity: 500 },
      { feature: "api_keys", quantity: 50 },
    ],
  },
  { id: "growth", name: "Growth", default: false, entitlements: [{ feature: "events", quantity: 2_000_000 }] },
];

function initialOrganization(): OrganizationDetail {
  return {
    id: ORGANIZATION,
    name: "Acme",
    created_at: "2026-11-02T09:15:00Z",
    require_mfa: false,
    members: [
      {
        user_id: "01936f3e-0a1b-7c2d-8e3f-4a5b6c7d8e01",
        email: "jane@acme.example",
        display_name: "Jane Doe",
        role: "owner",
        joined_at: "2026-11-02T09:15:00Z",
        disabled: false,
        account_deletion: null,
      },
      {
        user_id: "01936f3e-0a1b-7c2d-8e3f-4a5b6c7d8e02",
        email: "sam@acme.example",
        display_name: null,
        role: "viewer",
        joined_at: "2026-11-20T14:00:00Z",
        disabled: true,
        account_deletion: {
          request_id: ACCOUNT_DELETION,
          requested_at: "2026-12-29T08:30:00Z",
          cancellable_until: "2026-12-30T08:30:00Z",
        },
      },
    ],
    sites: [
      {
        id: SHOP,
        name: "Acme Shop",
        status: "active",
        created_at: "2026-11-02T09:20:00Z",
        hostnames: ["shop.acme.example", "www.acme.example"],
      },
      {
        id: BLOG,
        name: "Acme Blog",
        status: "active",
        created_at: "2026-11-10T09:20:00Z",
        hostnames: ["blog.acme.example"],
      },
    ],
    plan: {
      id: "early_access",
      name: "Early access",
      entitlements: PLANS[0].entitlements,
      subscription_plan: { id: "early_access", name: "Early access" },
      overridden: false,
    },
    quotas: [
      {
        scope: "production",
        state: "soft",
        events: 912_345,
        allowance: 1_000_000,
        period_starts_on: "2026-12-01",
        period_ends_on: "2026-12-31",
        grace_ends_at: null,
      },
    ],
    overrides: [],
    abuse_flags: [],
    // The shop's owner granted support access for two days; the blog is not covered.
    support_grants: [{
      id: GRANT,
      site_id: SHOP,
      note: "Ticket 4711, numbers since the redesign",
      created_at: new Date(Date.now() - 3_600_000).toISOString(),
      expires_at: new Date(Date.now() + 47 * 3_600_000).toISOString(),
    }],
    suspensions: [],
  };
}

function overview(siteId: string, range: string): SupportOverview {
  const days = range === "today" ? 1 : Number.parseInt(range, 10) || 30;
  const to = today();
  const from = new Date(Date.now() - (days - 1) * 86_400_000).toISOString().slice(0, 10);
  return {
    site_id: siteId,
    from,
    to,
    grant_id: GRANT,
    grant_expires_at: organization.support_grants[0]?.expires_at ?? new Date().toISOString(),
    visitors: 40 * days,
    visits: 55 * days,
    pageviews: 140 * days,
    bounce_rate: 41.2,
    visit_duration: 96,
    breakdowns: [
      { dimension: "channel", rows: [{ value: "Direct", visitors: 22 * days, pageviews: 70 * days },
        { value: "Organic search", visitors: 18 * days, pageviews: 70 * days }] },
      { dimension: "source", rows: [{ value: "google.com", visitors: 18 * days, pageviews: 70 * days }] },
      { dimension: "page", rows: [{ value: "/", visitors: 27 * days, pageviews: 43 * days },
        { value: "/pricing", visitors: 10 * days, pageviews: 13 * days }] },
      { dimension: "country", rows: [{ value: "DE", visitors: 25 * days, pageviews: 90 * days }] },
      { dimension: "device", rows: [{ value: "desktop", visitors: 30 * days, pageviews: 110 * days }] },
    ],
  };
}

let organization = initialOrganization();
let audit: AuditEntry[] = [];
let cancelledDeletions = new Set<string>();

/** Puts the fixtures back as they were (tests). */
export function resetFixtures(): void {
  organization = initialOrganization();
  audit = [];
  cancelledDeletions = new Set<string>();
}

const json = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });

const problem = (status: number, code: string, detail: string) =>
  new Response(JSON.stringify({ status, code, detail }), {
    status,
    headers: { "Content-Type": "application/problem+json" },
  });

const today = () => new Date().toISOString().slice(0, 10);

function record(method: string, path: string, status: number, action: string, targetId: string, reason?: string) {
  audit.unshift({
    id: crypto.randomUUID(),
    at: new Date().toISOString(),
    staff_email: FIXTURE_STAFF.email,
    method,
    path,
    status,
    action,
    target_type: "organization",
    target_id: targetId,
    reason: reason ?? null,
  });
}

/** Answers a request as the Admin API would. */
export function fixtureResponse(method: string, path: string, body?: unknown): Response {
  const url = new URL(path, "http://fixtures");
  const route = url.pathname.replace(/^\/internal\/admin\/v1/, "");
  const input = (body ?? {}) as Record<string, unknown>;
  const base = `/organizations/${ORGANIZATION}`;
  if (method === "GET" && route === "/me") return json(200, FIXTURE_STAFF);
  if (method === "GET" && route === "/plans") return json(200, { data: PLANS });
  if (method === "GET" && route === "/audit") return json(200, { data: audit });
  if (method === "GET" && route === "/organizations") {
    const q = (url.searchParams.get("q") ?? "").trim().toLowerCase();
    const matches = q.length >= 2 && (organization.name.toLowerCase().includes(q) || q === ORGANIZATION
      || organization.members.some((member) => member.email === q)
      || organization.sites.some((site) => site.hostnames.includes(q)));
    const found = matches ? [{
      id: organization.id,
      name: organization.name,
      created_at: organization.created_at,
      plan: { id: organization.plan.id, name: organization.plan.name },
      members: organization.members.length,
      sites: organization.sites.length,
      open_abuse_flags: organization.abuse_flags.filter((flag) => !flag.resolved_at).length,
    }] : [];
    return json(200, { data: found });
  }
  const cancel = route.match(/^\/account-deletions\/([^/]+)\/cancel$/);
  if (method === "POST" && cancel) {
    const member = organization.members.find((found) => found.account_deletion?.request_id === cancel[1]);
    if (cancelledDeletions.has(cancel[1])) {
      return problem(409, "conflict", "The account deletion can no longer be cancelled: it was already cancelled.");
    }
    if (!member) return problem(404, "not_found", "No account deletion with this ID.");
    cancelledDeletions.add(cancel[1]);
    organization = { ...organization, members: organization.members.map((found) => (found === member
      ? { ...found, disabled: false, account_deletion: null } : found)) };
    record("POST", url.pathname, 204, "account_deletion.cancelled", cancel[1], String(input.reason));
    return new Response(null, { status: 204 });
  }
  const lift = route.match(/^\/suspensions\/([^/]+)\/lift$/);
  if (method === "POST" && lift) {
    const found = organization.suspensions.find((suspension) => suspension.id === lift[1]);
    if (!found) return problem(404, "not_found", "No suspension with this ID.");
    if (!found.active) return problem(409, "conflict", "The suspension was already lifted.");
    const lifted: Suspension = { ...found, active: false, lifted_by: FIXTURE_STAFF.email, lifted_at: new Date().toISOString(),
      lift_reason: String(input.reason) };
    organization = { ...organization,
      suspensions: organization.suspensions.map((suspension) => (suspension.id === found.id ? lifted : suspension)) };
    record("POST", url.pathname, 200, "suspension.lifted", found.id, lifted.lift_reason ?? undefined);
    return json(200, lifted);
  }
  if (!route.startsWith(base)) return problem(404, "not_found", "No organization with this ID.");
  if (method === "GET" && route === base) {
    record("GET", url.pathname, 200, "organization.viewed", ORGANIZATION);
    return json(200, organization);
  }
  if (method === "POST" && route === `${base}/overrides`) {
    const override: PlanOverride = {
      id: crypto.randomUUID(),
      plan_id: (input.plan_id as string | null) ?? null,
      feature: (input.feature as string | null) ?? null,
      quantity: (input.quantity as number | null) ?? null,
      starts_on: today(),
      ends_on: String(input.ends_on),
      reason: String(input.reason),
      created_by: FIXTURE_STAFF.email ?? FIXTURE_STAFF.subject,
      created_at: new Date().toISOString(),
      revoked_by: null,
      revoked_at: null,
      active: true,
    };
    organization = { ...organization, overrides: [override, ...organization.overrides],
      plan: { ...organization.plan, overridden: true } };
    record("POST", url.pathname, 201, "plan_override.created", ORGANIZATION, override.reason);
    return json(201, override);
  }
  const revoke = route.match(new RegExp(`^${base}/overrides/([^/]+)/revoke$`));
  if (method === "POST" && revoke) {
    const found = organization.overrides.find((override) => override.id === revoke[1]);
    if (!found) return problem(404, "not_found", "No override with this ID.");
    const revoked = { ...found, ends_on: today(), revoked_by: FIXTURE_STAFF.email, revoked_at: new Date().toISOString(),
      active: false };
    const overrides = organization.overrides.map((override) => (override.id === found.id ? revoked : override));
    organization = { ...organization, overrides,
      plan: { ...organization.plan, overridden: overrides.some((override) => override.active) } };
    record("POST", url.pathname, 200, "plan_override.revoked", found.id, String(input.reason));
    return json(200, revoked);
  }
  if (method === "POST" && route === `${base}/abuse-flags`) {
    const flag: AbuseFlag = {
      id: crypto.randomUUID(),
      category: input.category as AbuseFlag["category"],
      note: String(input.note),
      created_by: FIXTURE_STAFF.email ?? FIXTURE_STAFF.subject,
      created_at: new Date().toISOString(),
      resolved_by: null,
      resolved_at: null,
      resolution: null,
    };
    organization = { ...organization, abuse_flags: [flag, ...organization.abuse_flags] };
    record("POST", url.pathname, 201, "abuse_flag.created", ORGANIZATION, flag.note);
    return json(201, flag);
  }
  const resolve = route.match(new RegExp(`^${base}/abuse-flags/([^/]+)/resolve$`));
  if (method === "POST" && resolve) {
    const found = organization.abuse_flags.find((flag) => flag.id === resolve[1]);
    if (!found) return problem(404, "not_found", "No abuse flag with this ID.");
    const resolved = found.resolved_at ? found : { ...found, resolved_by: FIXTURE_STAFF.email,
      resolved_at: new Date().toISOString(), resolution: String(input.reason) };
    organization = { ...organization,
      abuse_flags: organization.abuse_flags.map((flag) => (flag.id === found.id ? resolved : flag)) };
    record("POST", url.pathname, 200, "abuse_flag.resolved", found.id, String(input.reason));
    return json(200, resolved);
  }
  const site = route.match(new RegExp(`^${base}/sites/([^/]+)/overview$`));
  if (method === "GET" && site) {
    if (!organization.sites.some((candidate) => candidate.id === site[1])) {
      return problem(404, "not_found", "No site with this ID.");
    }
    const covered = organization.support_grants.some((grant) => grant.site_id === null || grant.site_id === site[1]);
    record("GET", url.pathname, covered ? 200 : 403, "support.viewed", site[1]);
    if (!covered) {
      return problem(403, "support_access_required", "No support access to this site is granted.");
    }
    return json(200, overview(site[1], url.searchParams.get("range") ?? "30d"));
  }
  if (method === "POST" && route === `${base}/suspensions`) {
    const siteId = typeof input.site_id === "string" ? input.site_id : null;
    if (organization.suspensions.some((suspension) => suspension.active && suspension.site_id === siteId)) {
      return problem(409, "conflict", siteId ? "The site is already suspended." : "The organization is already suspended.");
    }
    const suspension: Suspension = {
      id: crypto.randomUUID(),
      site_id: siteId,
      reason: String(input.reason),
      notice: String(input.notice),
      abuse_flag_id: typeof input.abuse_flag_id === "string" ? input.abuse_flag_id : null,
      created_by: FIXTURE_STAFF.email ?? FIXTURE_STAFF.subject,
      created_at: new Date().toISOString(),
      lifted_by: null,
      lifted_at: null,
      lift_reason: null,
      active: true,
    };
    organization = { ...organization, suspensions: [suspension, ...organization.suspensions] };
    record("POST", url.pathname, 201, "suspension.created", siteId ?? ORGANIZATION, suspension.reason);
    return json(201, suspension);
  }
  return problem(404, "not_found", "No endpoint serves this path.");
}

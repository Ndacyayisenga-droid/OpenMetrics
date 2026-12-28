import { FlagForm } from "@/components/FlagForm";
import { OverrideForm } from "@/components/OverrideForm";
import { ReasonForm } from "@/components/ReasonForm";
import { resolveAbuseFlag, revokeOverride } from "@/lib/actions";
import { daysAhead, formatDate, formatDateTime, formatQuantity, humanize } from "@/lib/format";
import type { AdminPlan, OrganizationDetail, PlanOverride } from "@/lib/types";

/** What an override gives, in words. */
export function describeOverride(override: PlanOverride, plans: AdminPlan[]): string {
  if (override.plan_id) {
    return `Plan ${plans.find((plan) => plan.id === override.plan_id)?.name ?? override.plan_id}`;
  }
  return `${humanize(override.feature ?? "")}: ${formatQuantity(override.quantity)}`;
}

/**
 * An organization's account metadata, with the overrides and flags staff can change. Admin-only controls are left
 * out for support; the Admin API refuses them anyway.
 */
export function OrganizationView({ organization, plans, admin }: {
  organization: OrganizationDetail;
  plans: AdminPlan[];
  admin: boolean;
}) {
  const hidden = { organization_id: organization.id };
  return (
    <>
      <h1>{organization.name}</h1>
      <p className="mono muted">
        {organization.id} · created {formatDate(organization.created_at)}
        {organization.require_mfa ? " · requires two-factor authentication" : ""}
      </p>

      <section aria-labelledby="plan">
        <h2 id="plan">Plan and limits</h2>
        <p>
          <strong>{organization.plan.name}</strong>
          {organization.plan.overridden
            ? ` (override in force; the subscription is ${organization.plan.subscription_plan.name})`
            : ""}
        </p>
        <ul className="pills">
          {organization.plan.entitlements.map((entitlement) => (
            <li key={entitlement.feature}>
              {humanize(entitlement.feature)}: {formatQuantity(entitlement.quantity)}
            </li>
          ))}
        </ul>
        {organization.quotas.length === 0 ? (
          <p className="muted">The event limit has not been evaluated yet.</p>
        ) : (
          <table>
            <caption>Event limit, current period</caption>
            <thead>
              <tr>
                <th scope="col">Scope</th>
                <th scope="col">State</th>
                <th scope="col">Events</th>
                <th scope="col">Allowance</th>
                <th scope="col">Period</th>
              </tr>
            </thead>
            <tbody>
              {organization.quotas.map((quota) => (
                <tr key={quota.scope}>
                  <td>{humanize(quota.scope)}</td>
                  <td>
                    <span className={`state state-${quota.state}`}>{quota.state}</span>
                    {quota.grace_ends_at ? ` until ${formatDateTime(quota.grace_ends_at)}` : ""}
                  </td>
                  <td>{quota.events.toLocaleString("en-US")}</td>
                  <td>{formatQuantity(quota.allowance)}</td>
                  <td>
                    {formatDate(quota.period_starts_on)} to {formatDate(quota.period_ends_on)}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </section>

      <section aria-labelledby="overrides">
        <h2 id="overrides">Overrides</h2>
        {organization.overrides.length === 0 ? <p className="muted">None.</p> : (
          <ul className="records">
            {organization.overrides.map((override) => (
              <li key={override.id} className={override.active ? "active" : "inactive"}>
                <div>
                  <strong>{describeOverride(override, plans)}</strong>
                  {" · "}
                  {formatDate(override.starts_on)} until {formatDate(override.ends_on)}
                  {override.active ? " · in force" : override.revoked_at ? " · revoked" : " · ended"}
                </div>
                <div className="muted">
                  {override.reason} · {override.created_by}
                  {override.revoked_by ? ` · revoked by ${override.revoked_by}` : ""}
                </div>
                {admin && override.active ? (
                  <ReasonForm action={revokeOverride} hidden={{ ...hidden, override_id: override.id }}
                    submit="Revoke" label="Why revoke it" />
                ) : null}
              </li>
            ))}
          </ul>
        )}
        {admin ? (
          <OverrideForm organizationId={organization.id} plans={plans} defaultEnd={daysAhead(30)}
            maxEnd={daysAhead(366)} />
        ) : null}
      </section>

      <section aria-labelledby="abuse">
        <h2 id="abuse">Abuse flags</h2>
        {organization.abuse_flags.length === 0 ? <p className="muted">None.</p> : (
          <ul className="records">
            {organization.abuse_flags.map((flag) => (
              <li key={flag.id} className={flag.resolved_at ? "inactive" : "active"}>
                <div>
                  <strong>{humanize(flag.category)}</strong> · {formatDateTime(flag.created_at)} · {flag.created_by}
                </div>
                <div>{flag.note}</div>
                {flag.resolved_at ? (
                  <div className="muted">
                    Resolved {formatDateTime(flag.resolved_at)} by {flag.resolved_by}: {flag.resolution}
                  </div>
                ) : admin ? (
                  <ReasonForm action={resolveAbuseFlag} hidden={{ ...hidden, flag_id: flag.id }} submit="Resolve"
                    label="How it was resolved" />
                ) : null}
              </li>
            ))}
          </ul>
        )}
        <FlagForm organizationId={organization.id} />
      </section>

      <section aria-labelledby="members">
        <h2 id="members">Members</h2>
        <table>
          <thead>
            <tr>
              <th scope="col">Email</th>
              <th scope="col">Name</th>
              <th scope="col">Role</th>
              <th scope="col">Joined</th>
            </tr>
          </thead>
          <tbody>
            {organization.members.map((member) => (
              <tr key={member.user_id}>
                <td>
                  {member.email}
                  {member.disabled ? <span className="muted"> (deletion requested)</span> : null}
                </td>
                <td>{member.display_name ?? "–"}</td>
                <td>{member.role}</td>
                <td>{formatDate(member.joined_at)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </section>

      <section aria-labelledby="sites">
        <h2 id="sites">Sites</h2>
        {organization.sites.length === 0 ? <p className="muted">None.</p> : (
          <table>
            <thead>
              <tr>
                <th scope="col">Site</th>
                <th scope="col">Hostnames</th>
                <th scope="col">Status</th>
                <th scope="col">Created</th>
              </tr>
            </thead>
            <tbody>
              {organization.sites.map((site) => (
                <tr key={site.id}>
                  <td>
                    {site.name}
                    <div className="mono muted">{site.id}</div>
                  </td>
                  <td>{site.hostnames.join(", ") || "–"}</td>
                  <td>{site.status}</td>
                  <td>{formatDate(site.created_at)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </section>
    </>
  );
}

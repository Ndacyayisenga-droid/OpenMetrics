"use client";
import { useId } from "react";
import { ActionForm } from "@/components/ActionForm";
import { createSuspension } from "@/lib/actions";
import { humanize } from "@/lib/format";
import type { AbuseFlag, OrganizationDetail } from "@/lib/types";

/**
 * Suspends the event collection of one site or of the whole organization. The reason is for staff; the notice is what
 * the owners get by notification and email.
 */
export function SuspendForm({ organizationId, sites, flags }: {
  organizationId: string;
  sites: OrganizationDetail["sites"];
  flags: AbuseFlag[];
}) {
  const id = useId();
  const open = flags.filter((flag) => !flag.resolved_at);
  return (
    <ActionForm action={createSuspension} hidden={{ organization_id: organizationId }} submit="Suspend">
      <div className="row">
        <label htmlFor={`${id}-site`}>Scope</label>
        <select id={`${id}-site`} name="site_id" defaultValue="">
          <option value="">Every site of the organization</option>
          {sites.filter((site) => site.status === "active").map((site) => (
            <option key={site.id} value={site.id}>
              {site.name}
            </option>
          ))}
        </select>
        {open.length > 0 ? (
          <>
            <label htmlFor={`${id}-flag`}>Abuse flag</label>
            <select id={`${id}-flag`} name="abuse_flag_id" defaultValue={open[0].id}>
              <option value="">None</option>
              {open.map((flag) => (
                <option key={flag.id} value={flag.id}>
                  {humanize(flag.category)}: {flag.note.slice(0, 40)}
                </option>
              ))}
            </select>
          </>
        ) : null}
      </div>
      <label htmlFor={`${id}-reason`}>Reason (staff only)</label>
      <input id={`${id}-reason`} name="reason" minLength={3} maxLength={500} required />
      <label htmlFor={`${id}-notice`}>Notice to the owners</label>
      <textarea id={`${id}-notice`} name="notice" minLength={3} maxLength={1000} required rows={2}
        placeholder="What happened, and what the owners should do to have collection resumed." />
    </ActionForm>
  );
}

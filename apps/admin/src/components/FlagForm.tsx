"use client";
import { useId } from "react";
import { ActionForm } from "@/components/ActionForm";
import { createAbuseFlag } from "@/lib/actions";
import { humanize } from "@/lib/format";
import { ABUSE_CATEGORIES } from "@/lib/types";

/** Flags suspected abuse; the note is the reason the audit records. */
export function FlagForm({ organizationId }: { organizationId: string }) {
  const id = useId();
  return (
    <ActionForm action={createAbuseFlag} hidden={{ organization_id: organizationId }} submit="Flag">
      <div className="row">
        <label htmlFor={`${id}-category`}>Category</label>
        <select id={`${id}-category`} name="category" defaultValue="spam">
          {ABUSE_CATEGORIES.map((category) => (
            <option key={category} value={category}>
              {humanize(category)}
            </option>
          ))}
        </select>
      </div>
      <label htmlFor={`${id}-note`}>Note</label>
      <textarea id={`${id}-note`} name="note" minLength={3} maxLength={2000} required rows={2} />
    </ActionForm>
  );
}

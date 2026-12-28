"use client";
import { useId, useState } from "react";
import { ActionForm } from "@/components/ActionForm";
import { createOverride } from "@/lib/actions";
import { humanize } from "@/lib/format";
import { FEATURES, type AdminPlan } from "@/lib/types";

/** Gives a plan, or one feature's limit, from today until a day. */
export function OverrideForm({ organizationId, plans, defaultEnd, maxEnd }: {
  organizationId: string;
  plans: AdminPlan[];
  defaultEnd: string;
  maxEnd: string;
}) {
  const [kind, setKind] = useState<"limit" | "plan">("limit");
  const id = useId();
  return (
    <ActionForm action={createOverride} hidden={{ organization_id: organizationId }} submit="Give override">
      <fieldset className="row">
        <legend>Override</legend>
        <label>
          <input type="radio" name="kind" value="limit" checked={kind === "limit"} onChange={() => setKind("limit")} />
          A limit
        </label>
        <label>
          <input type="radio" name="kind" value="plan" checked={kind === "plan"} onChange={() => setKind("plan")} />
          A plan
        </label>
      </fieldset>
      {kind === "limit" ? (
        <div className="row">
          <label htmlFor={`${id}-feature`}>Feature</label>
          <select id={`${id}-feature`} name="feature" defaultValue="events">
            {FEATURES.map((feature) => (
              <option key={feature} value={feature}>
                {humanize(feature)}
              </option>
            ))}
          </select>
          <label htmlFor={`${id}-quantity`}>Limit (empty for none)</label>
          <input id={`${id}-quantity`} name="quantity" inputMode="numeric" pattern="[0-9]*" />
        </div>
      ) : (
        <div className="row">
          <label htmlFor={`${id}-plan`}>Plan</label>
          <select id={`${id}-plan`} name="plan_id">
            {plans.map((plan) => (
              <option key={plan.id} value={plan.id}>
                {plan.name}
              </option>
            ))}
          </select>
        </div>
      )}
      <div className="row">
        <label htmlFor={`${id}-ends`}>Ends on (first day without it)</label>
        <input id={`${id}-ends`} name="ends_on" type="date" defaultValue={defaultEnd} max={maxEnd} required />
      </div>
      <label htmlFor={`${id}-reason`}>Reason</label>
      <input id={`${id}-reason`} name="reason" minLength={3} maxLength={500} required placeholder="Ticket and why" />
    </ActionForm>
  );
}

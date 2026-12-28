"use client";
import { useId } from "react";
import { ActionForm } from "@/components/ActionForm";
import type { ActionState } from "@/lib/actions";

/** A one-line form that asks for a reason, such as revoking an override or resolving a flag. */
export function ReasonForm({ action, hidden, submit, label }: {
  action: (state: ActionState, form: FormData) => Promise<ActionState>;
  hidden: Record<string, string>;
  submit: string;
  label: string;
}) {
  const id = useId();
  return (
    <ActionForm action={action} hidden={hidden} submit={submit} className="inline">
      <label htmlFor={id} className="sr-only">
        {label}
      </label>
      <input id={id} name="reason" minLength={3} maxLength={500} required placeholder={label} />
    </ActionForm>
  );
}

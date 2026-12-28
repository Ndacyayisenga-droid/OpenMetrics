"use client";
import { useActionState } from "react";
import type { ActionState } from "@/lib/actions";

/**
 * A form that runs a server action and shows its outcome. The hidden fields name what it acts on; the reason is
 * always asked for, because the Admin API records it.
 */
export function ActionForm({
  action,
  hidden,
  submit,
  children,
  className,
}: {
  action: (state: ActionState, form: FormData) => Promise<ActionState>;
  hidden: Record<string, string>;
  submit: string;
  children?: React.ReactNode;
  className?: string;
}) {
  const [state, run, pending] = useActionState(action, null);
  return (
    <form action={run} className={className ?? "stack"}>
      {Object.entries(hidden).map(([name, value]) => (
        <input key={name} type="hidden" name={name} value={value} />
      ))}
      {children}
      <div className="row">
        <button type="submit" className="primary" disabled={pending}>
          {pending ? "Saving…" : submit}
        </button>
        {state ? (
          <span role={state.ok ? "status" : "alert"} className={state.ok ? "ok" : "error"}>
            {state.message}
          </span>
        ) : null}
      </div>
    </form>
  );
}

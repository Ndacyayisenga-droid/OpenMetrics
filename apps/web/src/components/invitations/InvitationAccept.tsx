"use client";

import type { Schemas } from "@openmetrics/api-client";
import Link from "next/link";
import { useEffect, useState, useTransition } from "react";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { acceptInvitation, describeInvitation } from "@/lib/data/team-actions";
import { forgetInvitationToken, keepInvitationToken, keptInvitationToken } from "@/lib/invitation-token";
import { formatLongDate, t, type MessageKey } from "@/lib/messages";
import { roleLabel } from "@/lib/roles";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";

type State =
  | { step: "loading" }
  | { step: "failed"; error: MessageKey }
  | { step: "preview"; token: string; preview: Schemas["InvitationPreview"]; error?: MessageKey }
  | { step: "joined"; organization: Schemas["Organization"] };

/** Errors after which the link cannot work, so the kept token is forgotten. */
const FINAL: readonly MessageKey[] = ["invitation.unknown", "invitation.alreadyMember"];

/**
 * The invitation page for a signed-in user: what the invitation offers, and a button to join. The token comes from
 * the link's fragment, or from the sign-in page, which kept it while its owner signed in or signed up. The page joins
 * only when the button is pressed, so a mail scanner that opens links joins nobody.
 */
export function InvitationAccept() {
  const [state, setState] = useState<State>({ step: "loading" });
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();

  useEffect(() => {
    const token = keepInvitationToken() || keptInvitationToken();
    let current = true;
    if (!token) {
      // eslint-disable-next-line react-hooks/set-state-in-effect -- the token exists only in the browser
      setState({ step: "failed", error: "invitation.unknown" });
      return;
    }
    void describeInvitation(token).then((result) => {
      if (!current) return;
      if (result.ok) {
        setState({ step: "preview", token, preview: result.value });
        return;
      }
      if (FINAL.includes(result.error)) forgetInvitationToken();
      setState({ step: "failed", error: result.error });
    });
    return () => {
      current = false;
    };
  }, []);

  function join() {
    if (state.step !== "preview" || pending) return;
    const { token } = state;
    const key = idempotency.keyFor(token);
    startTransition(async () => {
      const result = await acceptInvitation(token, key);
      if (result.ok) {
        idempotency.reset();
        forgetInvitationToken();
        setState({ step: "joined", organization: result.value });
        return;
      }
      if (!result.keepKey) idempotency.reset();
      if (FINAL.includes(result.error)) forgetInvitationToken();
      setState({ ...state, error: result.error });
    });
  }

  return (
    <Card className="w-full max-w-md gap-5 px-6 py-8">
      <div className="flex flex-col gap-2 text-center">
        <p className="text-sm font-medium text-violet-600">{t("app.name")}</p>
        <h1 className="text-xl font-medium">{t("invitation.title")}</h1>
      </div>
      {state.step === "loading" && (
        <p role="status" className="text-center text-sm text-muted-foreground">
          {t("invitation.checking")}
        </p>
      )}
      {state.step === "failed" && (
        <>
          <p role="alert" className="rounded-lg bg-destructive/10 px-3 py-2 text-sm text-destructive">
            {t(state.error)}
          </p>
          <Link href="/" className="text-center text-sm text-link hover:underline">
            {t("invitation.toDashboard")}
          </Link>
        </>
      )}
      {state.step === "preview" && (
        <>
          <p className="text-center text-sm">
            {state.preview.invited_by
              ? t("invitation.offerBy", {
                  name: state.preview.invited_by,
                  organization: state.preview.organization_name,
                  role: roleLabel(state.preview.role),
                })
              : t("invitation.offer", { organization: state.preview.organization_name, role: roleLabel(state.preview.role) })}
          </p>
          <p className="text-center text-[13px] text-muted-foreground">
            {t("invitation.details", {
              email: state.preview.email,
              date: formatLongDate(state.preview.expires_at),
            })}
          </p>
          {state.error && (
            <p role="alert" className="rounded-lg bg-destructive/10 px-3 py-2 text-sm text-destructive">
              {t(state.error)}
            </p>
          )}
          {/* violet-600: white text on the primary colour (#8b5cf6) misses the 4.5:1 contrast for small text. */}
          <Button type="button" onClick={join} disabled={pending} className="h-10 bg-violet-600 hover:bg-violet-700">
            {pending
              ? t("invitation.joining")
              : t("invitation.join", { organization: state.preview.organization_name })}
          </Button>
        </>
      )}
      {state.step === "joined" && (
        <>
          <p role="status" className="rounded-lg bg-emerald-50 px-3 py-2 text-center text-sm text-emerald-800">
            {t("invitation.joined", { organization: state.organization.name, role: roleLabel(state.organization.role) })}
          </p>
          <Link href="/" className="text-center text-sm text-link hover:underline">
            {t("invitation.toDashboard")}
          </Link>
        </>
      )}
    </Card>
  );
}

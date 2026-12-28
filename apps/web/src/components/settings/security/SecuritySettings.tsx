"use client";

import { useState, useTransition } from "react";
import { Monitor } from "lucide-react";
import type { Schemas } from "@openmetrics/api-client";
import { Panel } from "@/components/common/Panel";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Switch } from "@/components/ui/switch";
import { endOtherSessions, endSession, setMfaRequirement } from "@/lib/data/security-actions";
import type { Security } from "@/lib/data/security";
import { describeDevice } from "@/lib/device";
import { formatLongDate, t, type MessageKey } from "@/lib/messages";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";

/**
 * Account security (C5) in Settings → General: whether the organization requires two-factor authentication, which
 * its owners change, and the browsers the user is signed in with, each of which can be signed out.
 */
export function SecuritySettings({ security }: { security: Security }) {
  return (
    <>
      {security.organization && <MfaCard organization={security.organization} />}
      <SessionsCard sessions={security.sessions} currentSessionId={security.currentSessionId} />
    </>
  );
}

/** The two-factor requirement: a switch for owners, a sentence for everyone else. Saves at once. */
function MfaCard({ organization }: { organization: NonNullable<Security["organization"]> }) {
  const [saved, setSaved] = useState(organization.requireMfa);
  const [error, setError] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();

  function onChange(checked: boolean) {
    if (pending) return;
    setError(null);
    const key = idempotency.keyFor({ organization: organization.id, requireMfa: checked });
    startTransition(async () => {
      const result = await setMfaRequirement(organization.id, checked, key);
      if (result.ok) {
        idempotency.reset();
        setSaved(result.value.require_mfa);
        return;
      }
      if (!result.keepKey) idempotency.reset();
      setError(result.error);
    });
  }

  if (!organization.canManage) {
    return (
      <Panel title={t("security.mfaTitle")}>
        <p className="text-[13px] text-muted-foreground">
          {t(saved ? "security.mfaRequired" : "security.mfaNotRequired", { organization: organization.name })}
        </p>
      </Panel>
    );
  }
  return (
    <Panel title={t("security.mfaTitle")}>
      <div className="flex flex-col gap-3 text-[13px]">
        <div className="flex items-center justify-between gap-4">
          <label htmlFor="require-mfa" className="text-sm">
            {t("security.mfaRequire")}
          </label>
          <Switch id="require-mfa" checked={saved} disabled={pending} onCheckedChange={onChange} aria-describedby="require-mfa-text" />
        </div>
        <p id="require-mfa-text" className="text-muted-foreground">
          {t("security.mfaText", { organization: organization.name })}
        </p>
        {error && (
          <p role="alert" className="text-destructive">
            {t(error)}
          </p>
        )}
      </div>
    </Panel>
  );
}

function deviceName(device: string | null): string {
  const described = describeDevice(device);
  if (described) return t("security.deviceOn", described);
  return device?.trim() ? device.trim().slice(0, 80) : t("security.unknownDevice");
}

/** The user's sessions, this browser first; every other one can be signed out, or all of them at once. */
function SessionsCard({ sessions, currentSessionId }: { sessions: Schemas["Session"][] | null; currentSessionId?: string }) {
  const [ended, setEnded] = useState<ReadonlySet<string>>(new Set());
  const [error, setError] = useState<MessageKey | null>(null);
  const [status, setStatus] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();
  const [ending, setEnding] = useState<string | null>(null);
  const idempotency = useIdempotencyKey();

  if (sessions === null) {
    return (
      <Panel title={t("security.sessionsTitle")}>
        <p role="status" className="text-[13px] text-muted-foreground">
          {t("security.sessionsUnavailable")}
        </p>
      </Panel>
    );
  }
  const visible = sessions
    .filter((session) => !ended.has(session.id))
    .toSorted((a, b) => Number(b.id === currentSessionId) - Number(a.id === currentSessionId));
  const others = visible.filter((session) => session.id !== currentSessionId);

  function end(sessionId: string | "others") {
    if (pending) return;
    setError(null);
    setStatus(null);
    setEnding(sessionId);
    const key = idempotency.keyFor({ end: sessionId });
    startTransition(async () => {
      const result = sessionId === "others" ? await endOtherSessions(currentSessionId, key) : await endSession(sessionId, key);
      setEnding(null);
      if (result.ok) {
        idempotency.reset();
        setEnded((previous) => new Set([...previous, ...(sessionId === "others" ? others.map((session) => session.id) : [sessionId])]));
        if (sessionId === "others") setStatus("security.endedOthers");
        return;
      }
      if (!result.keepKey) idempotency.reset();
      setError(result.error);
    });
  }

  return (
    <Panel
      title={t("security.sessionsTitle")}
      action={
        others.length > 0 && (
          <Button variant="outline" className="h-8 font-normal" disabled={pending} onClick={() => end("others")}>
            {ending === "others" ? t("security.signingOut") : t("security.signOutOthers")}
          </Button>
        )
      }
    >
      <div className="flex flex-col gap-3 text-[13px]">
        <p className="text-muted-foreground">{t("security.sessionsText")}</p>
        <ul aria-label={t("security.sessionsLabel")} className="flex flex-col divide-y divide-border">
          {visible.map((session) => {
            const name = deviceName(session.device);
            const current = session.id === currentSessionId;
            return (
              <li key={session.id} className="flex items-center gap-3 py-3">
                <Monitor className="size-4 shrink-0 text-muted-foreground" aria-hidden />
                <div className="flex min-w-0 flex-1 flex-col gap-0.5">
                  <p className="flex items-center gap-2 text-sm">
                    <span className="truncate">{name}</span>
                    {current && <Badge className="rounded-full bg-emerald-50 font-normal text-emerald-700">{t("security.thisBrowser")}</Badge>}
                  </p>
                  <p className="text-muted-foreground">
                    {t("security.lastUsed", { date: formatLongDate(session.last_used_at) })} ·{" "}
                    {t("security.signedIn", { date: formatLongDate(session.created_at) })}
                  </p>
                </div>
                {!current && (
                  <Button
                    variant="outline"
                    className="h-8 font-normal"
                    disabled={pending}
                    aria-label={t("security.signOutLabel", { device: name, date: formatLongDate(session.last_used_at) })}
                    onClick={() => end(session.id)}
                  >
                    {ending === session.id ? t("security.signingOut") : t("security.signOut")}
                  </Button>
                )}
              </li>
            );
          })}
        </ul>
        {error && (
          <p role="alert" className="text-destructive">
            {t(error)}
          </p>
        )}
        <p role="status" className="text-emerald-700">
          {status ? t(status) : ""}
        </p>
      </div>
    </Panel>
  );
}

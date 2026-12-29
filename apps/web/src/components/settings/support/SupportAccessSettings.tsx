"use client";

import type { Schemas } from "@openmetrics/api-client";
import { useState, useTransition, type FormEvent } from "react";
import { Panel } from "@/components/common/Panel";
import { Field, formatInstant, primaryButton } from "@/components/settings/data/shared";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { selectClass } from "@/components/websites/fields";
import { grantSupportAccess, revokeSupportAccess } from "@/lib/data/support-access-actions";
import type { SupportAccess } from "@/lib/data/support-access";
import { t, type MessageKey } from "@/lib/messages";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";
import { DocsLink } from "@/components/common/DocsLink";
import { DOCS } from "@/lib/docs";

/** The durations owners choose from, in hours. */
export const GRANT_HOURS = [1, 24, 72, 168] as const;

const ALL_SITES = "all";

/**
 * Support access and suspensions (C9) in Settings → General: suspensions of event collection for every member, and
 * for owners and admins the grants that let Open Metrics staff see the analytics, with how often staff looked. Owners
 * grant access for up to seven days and revoke it.
 */
export function SupportAccessSettings({ support }: { support: SupportAccess }) {
  return (
    <>
      <SuspensionsCard suspensions={support.suspensions} sites={support.sites} />
      {support.grants && <GrantsCard support={support} grants={support.grants} />}
    </>
  );
}

function siteName(sites: SupportAccess["sites"], siteId: string | null): string {
  if (siteId === null) return t("support.allSites");
  return sites.find((site) => site.id === siteId)?.name ?? t("support.deletedSite");
}

/** Suspensions in force, with the notice staff sent; nothing when there are none. */
function SuspensionsCard({ suspensions, sites }: { suspensions: Schemas["Suspension"][]; sites: SupportAccess["sites"] }) {
  const inForce = suspensions.filter((suspension) => suspension.in_force);
  if (inForce.length === 0) return null;
  return (
    <Panel title={t("support.suspendedTitle")} className="xl:col-span-2">
      <ul className="flex flex-col gap-3 text-[13px]">
        {inForce.map((suspension) => (
          <li key={suspension.id} className="rounded-md border border-destructive/40 p-3">
            <div role="alert">
              <p className="font-medium">
                {t("support.suspendedSince", { site: siteName(sites, suspension.site_id), time: formatInstant(suspension.created_at) })}
              </p>
              <p className="mt-1 whitespace-pre-line text-muted-foreground">{suspension.notice}</p>
            </div>
          </li>
        ))}
      </ul>
    </Panel>
  );
}

/** The grants: a form and revoke buttons for owners, the list for owners and admins. */
function GrantsCard({ support, grants }: { support: SupportAccess; grants: Schemas["SupportGrant"][] }) {
  const [list, setList] = useState(grants);
  const [error, setError] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();
  const [revoking, setRevoking] = useState<string | null>(null);
  const grantKey = useIdempotencyKey();
  const revokeKey = useIdempotencyKey();

  function onGrant(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending) return;
    const form = new FormData(event.currentTarget);
    const site = String(form.get("site") ?? ALL_SITES);
    const input = { siteId: site === ALL_SITES ? null : site, hours: Number(form.get("hours")), note: String(form.get("note") ?? "") };
    setError(null);
    const key = grantKey.keyFor(input);
    const target = event.currentTarget;
    startTransition(async () => {
      const result = await grantSupportAccess(support.organizationId, input, key);
      if (result.ok) {
        grantKey.reset();
        setList((previous) => [result.value, ...previous]);
        target.reset();
        return;
      }
      if (!result.keepKey) grantKey.reset();
      setError(result.error);
    });
  }

  function onRevoke(grantId: string) {
    if (pending) return;
    setError(null);
    setRevoking(grantId);
    const key = revokeKey.keyFor({ revoke: grantId });
    startTransition(async () => {
      const result = await revokeSupportAccess(support.organizationId, grantId, key);
      setRevoking(null);
      if (result.ok) {
        revokeKey.reset();
        setList((previous) => previous.map((grant) => (grant.id === grantId ? result.value : grant)));
        return;
      }
      if (!result.keepKey) revokeKey.reset();
      setError(result.error);
    });
  }

  return (
    <Panel title={t("support.title")} className="xl:col-span-2">
      <div className="flex flex-col gap-4 text-[13px]">
        <p className="text-muted-foreground">
          {t("support.text")}{" "}
          <DocsLink path={DOCS.supportAccess} className="text-link underline underline-offset-2">
            {t("support.howItWorks")}
          </DocsLink>
        </p>
        {support.canGrant ? (
          <form onSubmit={onGrant} className="grid gap-3 sm:grid-cols-[1fr_auto_1fr_auto] sm:items-end">
            <Field id="support-site" label={t("support.site")}>
              <select id="support-site" name="site" className={selectClass} defaultValue={ALL_SITES} disabled={pending}>
                <option value={ALL_SITES}>{t("support.allSites")}</option>
                {support.sites.map((site) => (
                  <option key={site.id} value={site.id}>
                    {site.name}
                  </option>
                ))}
              </select>
            </Field>
            <Field id="support-hours" label={t("support.duration")}>
              <select id="support-hours" name="hours" className={selectClass} defaultValue="24" disabled={pending}>
                {GRANT_HOURS.map((hours) => (
                  <option key={hours} value={hours}>
                    {t(`support.hours.${hours}` as MessageKey)}
                  </option>
                ))}
              </select>
            </Field>
            <Field id="support-note" label={t("support.note")}>
              <Input id="support-note" name="note" maxLength={500} placeholder={t("support.notePlaceholder")} disabled={pending} />
            </Field>
            <Button type="submit" disabled={pending} className={primaryButton}>
              {pending && revoking === null ? t("support.granting") : t("support.grant")}
            </Button>
          </form>
        ) : (
          <p className="text-muted-foreground">{t("support.ownersGrant")}</p>
        )}
        {error && (
          <p role="alert" className="text-destructive">
            {t(error)}
          </p>
        )}
        {list.length === 0 ? (
          <p className="text-muted-foreground">{t("support.none")}</p>
        ) : (
          <ul className="flex flex-col divide-y" aria-label={t("support.listLabel")}>
            {list.map((grant) => (
              <li key={grant.id} className="flex flex-wrap items-center justify-between gap-3 py-2.5">
                <div className="flex min-w-0 flex-col gap-0.5">
                  <p className="flex items-center gap-2">
                    <span className="font-medium">{siteName(support.sites, grant.site_id)}</span>
                    {grant.in_force ? (
                      <Badge variant="secondary">{t("support.inForce")}</Badge>
                    ) : (
                      <Badge variant="outline">{t(grant.revoked_at ? "support.revoked" : "support.expired")}</Badge>
                    )}
                  </p>
                  <p className="text-muted-foreground">
                    {t(grant.in_force ? "support.until" : "support.ended", {
                      time: formatInstant(grant.revoked_at ?? grant.expires_at),
                    })}
                    {grant.note ? ` · ${grant.note}` : ""}
                  </p>
                  <p className="text-muted-foreground">
                    {grant.views === 0
                      ? t("support.notViewed")
                      : t("support.viewed", { count: String(grant.views), time: formatInstant(grant.last_viewed_at ?? grant.created_at) })}
                  </p>
                </div>
                {support.canGrant && grant.in_force && (
                  <Button variant="outline" className="h-8 font-normal" disabled={pending} onClick={() => onRevoke(grant.id)}>
                    {revoking === grant.id ? t("support.revoking") : t("support.revoke")}
                  </Button>
                )}
              </li>
            ))}
          </ul>
        )}
      </div>
    </Panel>
  );
}

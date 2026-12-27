"use client";

import type { Schemas } from "@openmetrics/api-client";
import { useId, useState, useTransition, type FormEvent } from "react";
import { CopyButton } from "@/components/common/CopyButton";
import { Panel } from "@/components/common/Panel";
import { formatInstant, ListNote, primaryButton, StatusLine } from "@/components/settings/data/shared";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { createSharedLink, revokeSharedLink } from "@/lib/data/shared-link-actions";
import { t, type MessageKey } from "@/lib/messages";
import { SHARED_SECTIONS } from "@/lib/shared-dashboard";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";

/** A site has at most this many links (contracts/openapi.yaml, `SharedLinkList`). */
export const MAX_LINKS = 50;

const sectionLabel = (section: string) =>
  t(SHARED_SECTIONS.find((entry) => entry.value === section)?.label ?? "sharing.section.traffic");

/** The end of a date in the browser's timezone, as an instant, so a link works through the whole day it names. */
export function endOfDay(date: string): string {
  const [year, month, day] = date.split("-").map(Number);
  return new Date(year, month - 1, day, 23, 59, 59).toISOString();
}

/**
 * Settings → Sharing: read-only links to the current website's dashboard for people without an account, with the views
 * they share, an optional password and an optional expiry. A new link is shown once; afterwards only revoking it and
 * creating another gives a link again. Owners and admins only.
 */
export function SharingSettings({
  siteId,
  siteName,
  links,
  canManage,
}: {
  siteId?: string;
  siteName?: string;
  /** The site's links; `null` when they could not be loaded. */
  links: readonly Schemas["SharedLink"][] | null;
  canManage: boolean;
}) {
  if (!siteId) return <ListNote>{t("sharing.noSite")}</ListNote>;
  if (!canManage) {
    return (
      <Panel title={t("sharing.title")}>
        <p className="text-[13px] text-muted-foreground">{t("sharing.adminsOnly")}</p>
      </Panel>
    );
  }
  const full = (links?.length ?? 0) >= MAX_LINKS;
  return (
    <Panel title={t("sharing.title")}>
      <div className="flex flex-col gap-5 text-[13px]">
        <p className="text-muted-foreground">{t("sharing.text", { site: siteName ?? "" })}</p>
        {full ? <ListNote>{t("sharing.limit")}</ListNote> : <LinkForm siteId={siteId} />}
        {links === null ? (
          <ListNote>{t("sharing.loadFailed")}</ListNote>
        ) : links.length === 0 ? (
          <ListNote>{t("sharing.empty")}</ListNote>
        ) : (
          <ul className="divide-y divide-border" aria-label={t("sharing.listLabel")}>
            {links.map((link) => (
              <LinkRow key={link.id} siteId={siteId} link={link} />
            ))}
          </ul>
        )}
      </div>
    </Panel>
  );
}

function LinkForm({ siteId }: { siteId: string }) {
  const id = useId();
  const [name, setName] = useState("");
  const [sections, setSections] = useState<Schemas["SharedSection"][]>(["traffic", "sources", "pages"]);
  const [password, setPassword] = useState("");
  const [expires, setExpires] = useState("");
  const [nameInvalid, setNameInvalid] = useState(false);
  const [status, setStatus] = useState<{ ok: boolean; message: MessageKey } | null>(null);
  const [created, setCreated] = useState<string | null>(null);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();

  function toggle(section: Schemas["SharedSection"], on: boolean) {
    setSections((current) =>
      SHARED_SECTIONS.map((entry) => entry.value).filter((value) =>
        value === section ? on : current.includes(value),
      ),
    );
  }

  function problem(): MessageKey | null {
    if (!name.trim()) return "sharing.nameRequired";
    if (sections.length === 0) return "sharing.sectionsRequired";
    if (password && password.length < 8) return "sharing.passwordInvalid";
    return null;
  }

  function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending) return;
    const invalid = problem();
    if (invalid) {
      setNameInvalid(invalid === "sharing.nameRequired");
      setStatus({ ok: false, message: invalid });
      return;
    }
    const body: Schemas["SharedLinkInput"] = {
      name: name.trim(),
      sections,
      password: password || null,
      expires_at: expires ? endOfDay(expires) : null,
    };
    const key = idempotency.keyFor({ siteId, body });
    setNameInvalid(false);
    setStatus(null);
    setCreated(null);
    startTransition(async () => {
      const result = await createSharedLink(siteId, body, key);
      if (result.ok) {
        idempotency.reset();
        setCreated(`${window.location.origin}/share/${result.value.token}`);
        setName("");
        setPassword("");
        setExpires("");
        setStatus({ ok: true, message: "sharing.created" });
        return;
      }
      if (!result.keepKey) idempotency.reset();
      setNameInvalid(result.nameField === true);
      setStatus({ ok: false, message: result.error });
    });
  }

  return (
    <form onSubmit={onSubmit} aria-label={t("sharing.formLabel")} className="flex flex-col gap-4" noValidate>
      <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
        <div className="flex flex-col gap-1.5">
          <Label htmlFor={`${id}-name`} className="font-normal">{t("sharing.name")}</Label>
          <Input
            id={`${id}-name`}
            value={name}
            maxLength={60}
            onChange={(e) => setName(e.target.value)}
            aria-invalid={nameInvalid || undefined}
            placeholder={t("sharing.namePlaceholder")}
          />
        </div>
        <div className="flex flex-col gap-1.5">
          <Label htmlFor={`${id}-password`} className="font-normal">{t("sharing.password")}</Label>
          <Input
            id={`${id}-password`}
            type="password"
            autoComplete="new-password"
            value={password}
            maxLength={128}
            onChange={(e) => setPassword(e.target.value)}
            aria-describedby={`${id}-password-hint`}
          />
          <p id={`${id}-password-hint`} className="text-xs text-muted-foreground">{t("sharing.passwordHint")}</p>
        </div>
        <div className="flex flex-col gap-1.5">
          <Label htmlFor={`${id}-expires`} className="font-normal">{t("sharing.expires")}</Label>
          <Input
            id={`${id}-expires`}
            type="date"
            value={expires}
            onChange={(e) => setExpires(e.target.value)}
            aria-describedby={`${id}-expires-hint`}
          />
          <p id={`${id}-expires-hint`} className="text-xs text-muted-foreground">{t("sharing.expiresHint")}</p>
        </div>
      </div>
      <fieldset className="flex flex-col gap-2">
        <legend className="mb-1.5 text-sm">{t("sharing.sections")}</legend>
        <div className="grid grid-cols-1 gap-2 sm:grid-cols-2 xl:grid-cols-3">
          {SHARED_SECTIONS.map((entry) => (
            <label key={entry.value} className="flex items-start gap-2 rounded-md border border-border p-2.5">
              <input
                type="checkbox"
                className="mt-0.5 size-4 accent-violet-600"
                checked={sections.includes(entry.value)}
                onChange={(e) => toggle(entry.value, e.target.checked)}
              />
              <span>
                <span className="block text-sm">{t(entry.label)}</span>
                <span className="block text-xs text-muted-foreground">{t(entry.hint)}</span>
              </span>
            </label>
          ))}
        </div>
      </fieldset>
      <div>
        <Button type="submit" disabled={pending} className={primaryButton}>
          {pending ? t("dataSettings.sending") : t("sharing.create")}
        </Button>
      </div>
      <StatusLine status={status} />
      {created && (
        <div className="flex flex-col gap-2 rounded-lg border border-violet-200 bg-violet-50 p-3">
          <p className="text-sm text-violet-950">{t("sharing.createdOnce")}</p>
          <div className="flex items-center gap-2">
            <code className="min-w-0 flex-1 truncate rounded bg-white px-2 py-1 font-mono text-[12px]" aria-label={t("sharing.newLink")}>
              {created}
            </code>
            <CopyButton text={created} />
          </div>
        </div>
      )}
    </form>
  );
}

function LinkRow({ siteId, link }: { siteId: string; link: Schemas["SharedLink"] }) {
  const [confirming, setConfirming] = useState(false);
  const [error, setError] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();
  const idempotency = useIdempotencyKey();
  // Read once: whether the link had expired when the page was shown.
  const [now] = useState(() => Date.now());
  const expired = link.expires_at !== null && new Date(link.expires_at).getTime() <= now;

  function revoke() {
    const key = idempotency.keyFor(link.id);
    setError(null);
    startTransition(async () => {
      const result = await revokeSharedLink(siteId, link.id, key);
      if (result.ok) {
        idempotency.reset();
        return;
      }
      if (!result.keepKey) idempotency.reset();
      setError(result.error);
    });
  }

  return (
    <li className="flex flex-wrap items-start gap-3 py-3">
      <div className="min-w-0 flex-1">
        <p className="text-sm">
          {link.name}
          {link.password_protected && <span className="ml-2 text-xs text-muted-foreground">{t("sharing.withPassword")}</span>}
          {expired && <span className="ml-2 text-xs text-destructive">{t("sharing.expired")}</span>}
        </p>
        <p className="text-muted-foreground">{link.sections.map(sectionLabel).join(", ")}</p>
        <p className="text-muted-foreground">
          {link.expires_at ? t("sharing.expiresAt", { time: formatInstant(link.expires_at) }) : t("sharing.noExpiry")}
          {" · "}
          {link.last_viewed_at ? t("sharing.lastViewed", { time: formatInstant(link.last_viewed_at) }) : t("sharing.neverViewed")}
        </p>
        {error && (
          <p className="mt-1 text-destructive" role="alert">
            {t(error)}
          </p>
        )}
      </div>
      {confirming ? (
        <div className="flex items-center gap-2" role="group" aria-label={t("sharing.confirmRevoke", { name: link.name })}>
          <span>{t("sharing.confirmRevoke", { name: link.name })}</span>
          <Button variant="destructive" className="h-8 font-normal" disabled={pending} onClick={revoke}>
            {t("sharing.revoke")}
          </Button>
          <Button variant="outline" className="h-8 font-normal" disabled={pending} onClick={() => setConfirming(false)}>
            {t("sharing.cancel")}
          </Button>
        </div>
      ) : (
        <Button variant="outline" className="h-8 font-normal" onClick={() => setConfirming(true)}>
          {t("sharing.revoke")} <span className="sr-only">{link.name}</span>
        </Button>
      )}
    </li>
  );
}

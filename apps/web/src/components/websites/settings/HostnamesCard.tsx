"use client";

import { useState, useTransition, type FormEvent } from "react";
import { Globe, X } from "lucide-react";
import { Panel } from "@/components/common/Panel";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { DOMAIN_RE, FieldError, normalise } from "@/components/websites/fields";
import { addAllowedHostname, removeAllowedHostname } from "@/lib/data/site-settings-actions";
import { t, type MessageKey } from "@/lib/messages";
import { useIdempotencyKey } from "@/lib/use-idempotency-key";
import { cn } from "@/lib/utils";

const MAX_HOSTNAMES = 20;

/** The domains events are accepted from: add one, or remove one while at least one stays. */
export function HostnamesCard({ siteId, hostnames }: { siteId: string; hostnames: readonly string[] }) {
  const [domain, setDomain] = useState("");
  const [fieldError, setFieldError] = useState<MessageKey | null>(null);
  const [listError, setListError] = useState<MessageKey | null>(null);
  const [pending, startTransition] = useTransition();
  const [removing, setRemoving] = useState<string | null>(null);
  const adding = useIdempotencyKey();
  const removal = useIdempotencyKey();

  function onAdd(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending) return;
    setListError(null);
    const hostname = normalise(domain);
    const invalid: MessageKey | null = !DOMAIN_RE.test(hostname)
      ? "websitesPage.domainInvalid"
      : hostnames.includes(hostname)
        ? "siteSettings.hostnameDuplicate"
        : hostnames.length >= MAX_HOSTNAMES
          ? "siteSettings.hostnameLimit"
          : null;
    setFieldError(invalid);
    if (invalid) return;
    const key = adding.keyFor({ siteId, hostname });
    startTransition(async () => {
      const result = await addAllowedHostname(siteId, hostname, key);
      if (result.ok) {
        adding.reset();
        setDomain("");
        return;
      }
      if (!result.keepKey) adding.reset();
      setFieldError(result.fieldErrors.hostname ?? result.error ?? "siteSettings.hostnameAddFailed");
    });
  }

  function onRemove(hostname: string) {
    if (pending) return;
    setListError(null);
    setRemoving(hostname);
    const key = removal.keyFor({ siteId, hostname });
    startTransition(async () => {
      const result = await removeAllowedHostname(siteId, hostname, key);
      setRemoving(null);
      if (result.ok) {
        removal.reset();
        return;
      }
      if (!result.keepKey) removal.reset();
      setListError(result.error ?? "siteSettings.hostnameRemoveFailed");
    });
  }

  const onlyOne = hostnames.length <= 1;

  return (
    <Panel title={t("siteSettings.hostnames")}>
      <p className="-mt-2 mb-4 text-[13px] text-muted-foreground">{t("siteSettings.hostnamesText")}</p>
      <ul className="flex flex-col divide-y divide-border rounded-lg border border-border">
        {hostnames.map((hostname) => (
          <li key={hostname} className="flex items-center gap-3 px-3 py-2">
            <Globe className="size-4 shrink-0 text-muted-foreground" aria-hidden />
            <span className={cn("flex-1 truncate text-sm", removing === hostname && "text-muted-foreground line-through")}>
              {hostname}
            </span>
            <Button
              variant="ghost"
              size="icon"
              className="size-8 text-muted-foreground hover:text-destructive"
              aria-label={t("siteSettings.hostnameRemove", { domain: hostname })}
              title={onlyOne ? t("siteSettings.lastHostname") : undefined}
              disabled={pending || onlyOne}
              onClick={() => onRemove(hostname)}
            >
              <X className="size-4" aria-hidden />
            </Button>
          </li>
        ))}
      </ul>
      <p role="alert" className={cn("mt-2 text-[13px] text-destructive", !listError && "sr-only")}>
        {listError ? t(listError) : ""}
      </p>
      <form onSubmit={onAdd} className="mt-3 flex flex-col gap-2" noValidate>
        <Label htmlFor="hostname-new" className="font-normal">{t("siteSettings.hostnameLabel")}</Label>
        <div className="flex gap-2">
          <Input
            id="hostname-new"
            value={domain}
            onChange={(e) => setDomain(e.target.value)}
            placeholder={t("websitesPage.domainPlaceholder")}
            aria-invalid={fieldError ? true : undefined}
            aria-describedby={fieldError ? "hostname-new-error" : undefined}
            autoComplete="off"
            className="h-9"
          />
          <Button type="submit" variant="outline" disabled={pending} className="h-9 shrink-0 font-normal">
            {pending && !removing ? t("siteSettings.hostnameAdding") : t("siteSettings.hostnameAdd")}
          </Button>
        </div>
        <FieldError id="hostname-new-error" error={fieldError ?? undefined} />
      </form>
    </Panel>
  );
}

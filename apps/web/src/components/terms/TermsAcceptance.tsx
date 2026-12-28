"use client";

import { useId, useState, useTransition, type FormEvent } from "react";
import { ExternalLink, ScrollText } from "lucide-react";
import { useRouter } from "next/navigation";
import { formatInstant, primaryButton } from "@/components/settings/data/shared";
import { Button } from "@/components/ui/button";
import { logout } from "@/lib/auth/actions";
import { acceptTerms } from "@/lib/data/terms-actions";
import type { Legal } from "@/lib/data/types";
import { t, type MessageKey } from "@/lib/messages";

/** A link to a legal page on the website, in a new tab. */
function LegalLink({ href, label }: { href: string; label: MessageKey }) {
  return (
    <a href={href} target="_blank" rel="noopener noreferrer" className="inline-flex items-center gap-1 text-link underline underline-offset-2">
      {t(label)}
      <ExternalLink className="size-3.5" aria-hidden />
      <span className="sr-only">{t("common.opensInNewTab")}</span>
    </a>
  );
}

/**
 * Asks the user to accept the current terms of service, after sign-up and whenever they change (src/lib/api/backend.ts
 * sends every `403 terms_not_accepted` here). Says so when they are accepted already or the service requires none.
 */
export function TermsAcceptance({ legal }: { legal: Legal }) {
  const router = useRouter();
  const checkbox = useId();
  const [pending, startTransition] = useTransition();
  const [error, setError] = useState<MessageKey | null>(null);
  const terms = legal.terms;

  function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending || !terms) return;
    setError(null);
    startTransition(async () => {
      const result = await acceptTerms(terms.version);
      if (!result.ok) {
        setError(result.error);
        return;
      }
      router.push("/");
      router.refresh();
    });
  }

  const links = (
    <ul className="flex flex-col gap-1.5 text-sm">
      <li>
        <LegalLink href={legal.links.terms} label="terms.linkTerms" />
      </li>
      <li>
        <LegalLink href={legal.links.privacy} label="terms.linkPrivacy" />
      </li>
      <li>
        <LegalLink href={legal.links.dpa} label="terms.linkDpa" />
      </li>
    </ul>
  );

  return (
    <section aria-labelledby="terms-title" className="flex w-full max-w-md flex-col gap-5 rounded-xl border border-border bg-card p-8 shadow-sm">
      <ScrollText className="size-8 text-violet-600" aria-hidden />
      <h1 id="terms-title" className="text-xl font-medium">
        {t("terms.title")}
      </h1>
      {!terms ? (
        <p className="text-sm text-muted-foreground">{t("terms.none")}</p>
      ) : terms.acceptedAt ? (
        <>
          <p className="text-sm text-muted-foreground">{t("terms.accepted", { version: terms.version, time: formatInstant(terms.acceptedAt) })}</p>
          {links}
        </>
      ) : (
        <form onSubmit={onSubmit} className="flex flex-col gap-4">
          <p className="text-sm text-muted-foreground">{t("terms.text", { version: terms.version })}</p>
          {links}
          <div className="flex items-start gap-2 text-sm">
            <input id={checkbox} name="accept" type="checkbox" required className="mt-0.5 size-4 accent-violet-600" disabled={pending} />
            <label htmlFor={checkbox}>{t("terms.checkbox")}</label>
          </div>
          {error && (
            <p role="alert" className="text-[13px] text-destructive">
              {t(error)}
            </p>
          )}
          <div className="flex flex-wrap gap-3">
            <Button type="submit" disabled={pending} className={primaryButton}>
              {pending ? t("terms.accepting") : t("terms.accept")}
            </Button>
            <Button type="button" variant="outline" className="h-9 font-normal" disabled={pending} onClick={() => startTransition(() => logout())}>
              {t("terms.signOut")}
            </Button>
          </div>
        </form>
      )}
      {(!terms || terms.acceptedAt) && (
        <Button variant="outline" className="h-9 self-start font-normal" onClick={() => router.push("/")}>
          {t("terms.continue")}
        </Button>
      )}
    </section>
  );
}

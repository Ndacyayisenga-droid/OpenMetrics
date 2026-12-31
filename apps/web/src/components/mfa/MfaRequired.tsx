"use client";

import { useState, useTransition } from "react";
import { ExternalLink, ShieldCheck } from "lucide-react";
import { useRouter } from "next/navigation";
import { Button, buttonVariants } from "@/components/ui/button";
import { cn } from "@/lib/utils";
import { logout } from "@/lib/auth/actions";
import { selectOrganization } from "@/lib/data/organization-actions";
import { t, type MessageKey } from "@/lib/messages";

/**
 * Explains that the organization requires two-factor authentication: the user sets it up on the identity provider's
 * account page and continues, opens another of their organizations, or signs out.
 */
export function MfaRequired({
  organizationName,
  accountManagementUrl,
  others,
}: {
  /** The organization that requires it, or undefined when it is not known. */
  organizationName?: string;
  accountManagementUrl: string;
  /** The user's organizations that do not require it. */
  others: readonly { id: string; name: string }[];
}) {
  const router = useRouter();
  const [pending, startTransition] = useTransition();
  const [error, setError] = useState<MessageKey | null>(null);

  function open(organizationId: string) {
    setError(null);
    startTransition(async () => {
      const result = await selectOrganization(organizationId);
      if (!result.ok) {
        setError(result.error);
        return;
      }
      router.push("/");
      router.refresh();
    });
  }

  return (
    <section aria-labelledby="mfa-required-title" className="flex w-full max-w-md flex-col gap-5 rounded-xl border border-border bg-card p-8 shadow-sm">
      <ShieldCheck className="size-8 text-violet-600" aria-hidden />
      <h1 id="mfa-required-title" className="text-xl font-medium">
        {t("mfaRequired.title")}
      </h1>
      <p className="text-sm text-muted-foreground">
        {organizationName ? t("mfaRequired.text", { organization: organizationName }) : t("mfaRequired.textGeneric")}
      </p>
      <div className="flex flex-wrap gap-3">
        <a
          href={accountManagementUrl}
          target="_blank"
          rel="noopener noreferrer"
          className={cn(buttonVariants(), "h-9 bg-violet-600 font-normal text-white hover:bg-violet-700 hover:text-white")}
        >
          {t("mfaRequired.setUp")}
          <ExternalLink className="size-3.5" aria-hidden />
          <span className="sr-only">{t("common.opensInNewTab")}</span>
        </a>
        <Button variant="outline" className="h-9 font-normal" disabled={pending} onClick={() => router.push("/")}>
          {t("mfaRequired.continue")}
        </Button>
      </div>
      <p className="text-[13px] text-muted-foreground">{t("mfaRequired.signInAgain")}</p>
      {others.length > 0 && (
        <div className="flex flex-col gap-2 text-sm">
          <p className="text-muted-foreground">{t("mfaRequired.other")}</p>
          <ul className="flex flex-col gap-1">
            {others.map((organization) => (
              <li key={organization.id}>
                <Button variant="link" className="h-auto p-0 font-normal text-link" disabled={pending} onClick={() => open(organization.id)}>
                  {organization.name}
                </Button>
              </li>
            ))}
          </ul>
        </div>
      )}
      {error && (
        <p role="alert" className="text-[13px] text-destructive">
          {t(error)}
        </p>
      )}
      <form action={logout}>
        <Button type="submit" variant="ghost" className="h-8 px-0 font-normal text-muted-foreground">
          {t("mfaRequired.signOut")}
        </Button>
      </form>
    </section>
  );
}

import type { Metadata } from "next";
import Link from "next/link";
import type { ReactNode } from "react";
import { Check } from "lucide-react";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { SnippetTabs } from "@/components/developers/CodeSnippets";
import { CreateSiteStep } from "@/components/onboarding/CreateSiteStep";
import { InstallationCheck } from "@/components/onboarding/InstallationCheck";
import { Card } from "@/components/ui/card";
import { checkInstallation } from "@/lib/data/onboarding-actions";
import { getSites, getTrackingSnippets } from "@/lib/data/sites";
import { t } from "@/lib/messages";
import type { TrackingSnippet } from "@/lib/tracking-snippet";
import { loadSiteParam, withSite } from "@/lib/search-params";
import { cn } from "@/lib/utils";

export const metadata: Metadata = { title: t("onboarding.title") };

/**
 * Onboarding (docs/ARCHITECTURE.md, section 3.5): add a website, install its snippet, wait for its first event.
 * The dashboard sends organizations without a website here; the Websites page links a waiting site's setup here.
 * Without a `site` parameter naming one of the organization's sites, it starts at the first step.
 */
export default async function OnboardingPage({ searchParams }: PageProps<"/onboarding">) {
  const [{ site: selected }, sites] = await Promise.all([loadSiteParam(searchParams), getSites()]);
  const site = sites.find(({ id }) => id === selected);
  const [snippets, installation] = site ? await Promise.all([getTrackingSnippets(site.id), checkInstallation(site.id)]) : [];

  return (
    <PageShell>
      <PageHeader title={t("onboarding.title")} subtitle={t("onboarding.subtitle")} />
      <ol className="flex max-w-3xl flex-col gap-5">
        <Step number={1} title={t("onboarding.step1")} done={Boolean(site)}>
          {site ? (
            <p className="text-sm text-muted-foreground">{t("onboarding.added", { name: site.name })}</p>
          ) : (
            <CreateSiteStep existing={sites.flatMap(({ hostnames }) => hostnames)} />
          )}
        </Step>
        <Step number={2} title={t("onboarding.step2")}>
          {site && <InstallStep siteId={site.id} hostnames={site.hostnames} snippets={snippets ?? null} />}
        </Step>
        <Step number={3} title={t("onboarding.step3")}>
          {site && <InstallationCheck siteId={site.id} initial={installation ?? null} />}
        </Step>
      </ol>
    </PageShell>
  );
}

function Step({ number, title, done, children }: { number: number; title: string; done?: boolean; children: ReactNode }) {
  return (
    <li>
      <Card className="gap-4 p-6">
        <h2 className={cn("flex items-center gap-3 text-base font-medium", !children && "text-muted-foreground")}>
          <span
            className={cn(
              "grid size-6 shrink-0 place-items-center rounded-full border text-xs",
              done ? "border-emerald-600 bg-emerald-600 text-white" : "border-violet-300 text-violet-600",
            )}
          >
            {done ? <Check className="size-3.5" aria-label={t("onboarding.done")} /> : number}
          </span>
          {title}
        </h2>
        {children}
      </Card>
    </li>
  );
}

function InstallStep({ siteId, hostnames, snippets }: { siteId: string; hostnames: readonly string[]; snippets: TrackingSnippet[] | null }) {
  return (
    <div className="flex flex-col gap-4">
      <p className="text-sm text-muted-foreground">{t("onboarding.installText")}</p>
      {snippets ? <SnippetTabs snippets={snippets} /> : <p className="text-sm text-destructive">{t("onboarding.noKey")}</p>}
      <p className="text-[13px] text-muted-foreground">
        {t("onboarding.hostnames", { hostnames: hostnames.join(", ") })}{" "}
        <Link href={withSite(`/websites/${siteId}/settings`, siteId)} className="text-link underline underline-offset-2">
          {t("onboarding.settings")}
        </Link>
      </p>
      <p className="text-[13px]">
        <Link href="/docs/installation" className="text-link underline underline-offset-2">
          {t("onboarding.installGuide")}
        </Link>
      </p>
    </div>
  );
}

import type { Metadata } from "next";
import Link from "next/link";
import type { ReactNode } from "react";
import { Check } from "lucide-react";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { CreateSiteStep } from "@/components/onboarding/CreateSiteStep";
import { FrameworkGuide } from "@/components/onboarding/FrameworkGuide";
import { InstallationCheck } from "@/components/onboarding/InstallationCheck";
import { Troubleshooting } from "@/components/onboarding/Troubleshooting";
import { Card } from "@/components/ui/card";
import { checkInstallation, recentRejections } from "@/lib/data/onboarding-actions";
import { getInstallGuide, getSites, type InstallGuide } from "@/lib/data/sites";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";
import { loadOnboardingParams, withSite } from "@/lib/search-params";
import { cn } from "@/lib/utils";
import { DocsLink } from "@/components/common/DocsLink";
import { DOCS } from "@/lib/docs";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("onboarding.title") };
}

/**
 * Onboarding (docs/ARCHITECTURE.md, section 3.5 and C3): add a website, install its snippet with the guide for the
 * chosen framework (`?framework=`), wait for its first event while explaining what usually goes wrong, then suggest
 * the next steps. The dashboard sends organizations without a website here; the Websites page links a waiting site's
 * setup here. Without a `site` parameter naming one of the organization's sites, it starts at the first step.
 */
export default async function OnboardingPage({ searchParams }: PageProps<"/[lang]/onboarding">) {
  await initLocale();
  const [{ site: selected, framework }, sites] = await Promise.all([loadOnboardingParams(searchParams), getSites()]);
  const site = sites.find(({ id }) => id === selected);
  const [install, installation, rejections] = site
    ? await Promise.all([getInstallGuide(site.id, framework), checkInstallation(site.id), recentRejections(site.id)])
    : [];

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
          {site && <InstallStep siteId={site.id} hostnames={site.hostnames} install={install ?? null} />}
        </Step>
        <Step number={3} title={t("onboarding.step3")}>
          {site && (
            <InstallationCheck
              siteId={site.id}
              initial={installation ?? null}
              initialRejections={rejections}
              troubleshooting={
                <Troubleshooting
                  siteId={site.id}
                  trackingKey={install?.key ?? null}
                  hostnames={site.hostnames}
                  scriptOrigin={install?.scriptOrigin ?? null}
                />
              }
            />
          )}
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

function InstallStep({ siteId, hostnames, install }: { siteId: string; hostnames: readonly string[]; install: InstallGuide | null }) {
  return (
    <div className="flex flex-col gap-4">
      <p className="text-sm text-muted-foreground">{t("onboarding.installText")}</p>
      {install ? <FrameworkGuide siteId={siteId} guide={install.guide} /> : <p className="text-sm text-destructive">{t("onboarding.noKey")}</p>}
      <p className="text-[13px] text-muted-foreground">
        {t("onboarding.hostnames", { hostnames: hostnames.join(", ") })}{" "}
        <Link href={withSite(`/websites/${siteId}/settings`, siteId)} className="text-link underline underline-offset-2">
          {t("onboarding.settings")}
        </Link>
      </p>
      <p className="text-[13px]">
        <DocsLink path={DOCS.website} className="text-link underline underline-offset-2">
          {t("onboarding.installGuide")}
        </DocsLink>
      </p>
    </div>
  );
}

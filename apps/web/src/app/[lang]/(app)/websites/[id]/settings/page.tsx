import type { Metadata } from "next";
import Link from "next/link";
import { notFound } from "next/navigation";
import { ArrowLeft } from "lucide-react";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { DangerZoneCard } from "@/components/websites/settings/DangerZoneCard";
import { GeneralCard } from "@/components/websites/settings/GeneralCard";
import { HostnamesCard } from "@/components/websites/settings/HostnamesCard";
import { PrivacyCard } from "@/components/websites/settings/PrivacyCard";
import { TrackingKeyCard } from "@/components/websites/settings/TrackingKeyCard";
import { toSiteOption } from "@/lib/data/mappers";
import { getCurrentOrganization, getSiteSettings } from "@/lib/data/sites";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";
import { roleAccess } from "@/lib/roles";
import { withSite } from "@/lib/search-params";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("siteSettings.metaTitle") };
}

/** Site ids are UUIDs (contract, `Id`); anything else cannot be a site, so it is a 404 without asking the API. */
const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export default async function WebsiteSettingsPage({ params }: PageProps<"/[lang]/websites/[id]/settings">) {
  await initLocale();
  const { id } = await params;
  const [settings, organization] = await Promise.all([
    UUID_RE.test(id) ? getSiteSettings(id) : undefined,
    getCurrentOrganization(),
  ]);
  if (!settings) notFound();
  const { canManageSite, canManageOrganization } = roleAccess(organization?.role);
  const { site, trackingKeys } = settings;
  const { label } = toSiteOption(site);

  return (
    <PageShell>
      <Link
        href={withSite("/websites", site.id)}
        className="-mb-3 flex w-fit items-center gap-1.5 text-[13px] text-muted-foreground hover:text-foreground"
      >
        <ArrowLeft className="size-3.5" aria-hidden />
        {t("siteSettings.back")}
      </Link>
      <PageHeader title={t("siteSettings.title", { name: site.name })} subtitle={t("siteSettings.subtitle")} />
      {!canManageSite && <p className="-mt-2 text-sm text-muted-foreground">{t("siteSettings.readOnly")}</p>}
      <div className="grid grid-cols-1 gap-5 xl:grid-cols-2">
        {/* A disabled fieldset disables every control of the cards for the roles that may not change them. */}
        <fieldset disabled={!canManageSite} className="flex min-w-0 flex-col gap-5">
          <GeneralCard
            siteId={site.id}
            name={site.name}
            timezone={site.timezone}
            reportingCurrency={site.reporting_currency}
            personalDataGuard={site.personal_data_guard}
          />
          <HostnamesCard siteId={site.id} hostnames={site.hostnames} />
        </fieldset>
        <div className="flex flex-col gap-5">
          <TrackingKeyCard siteId={site.id} trackingKeys={trackingKeys} canManage={canManageSite} />
          <PrivacyCard
            retentionMonths={site.retention_months}
            manageHref={`${withSite("/settings", site.id)}&tab=privacy`}
          />
        </div>
        {canManageOrganization && (
          <div className="xl:col-span-2">
            <DangerZoneCard site={{ id: site.id, label }} />
          </div>
        )}
      </div>
    </PageShell>
  );
}

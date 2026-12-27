import type { Metadata } from "next";
import Link from "next/link";
import { notFound } from "next/navigation";
import { ArrowLeft } from "lucide-react";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { DangerZoneCard } from "@/components/websites/settings/DangerZoneCard";
import { DntCard } from "@/components/websites/settings/DntCard";
import { ExclusionsCard } from "@/components/websites/settings/ExclusionsCard";
import { GeneralCard } from "@/components/websites/settings/GeneralCard";
import { HostnamesCard } from "@/components/websites/settings/HostnamesCard";
import { LocationPrecisionCard } from "@/components/websites/settings/LocationPrecisionCard";
import { OwnVisitsCard } from "@/components/websites/settings/OwnVisitsCard";
import { PrivacyCard } from "@/components/websites/settings/PrivacyCard";
import { TrackingKeyCard } from "@/components/websites/settings/TrackingKeyCard";
import { toSiteOption } from "@/lib/data/mappers";
import { getSiteSettings } from "@/lib/data/sites";
import { t } from "@/lib/messages";
import { withSite } from "@/lib/search-params";

export const metadata: Metadata = { title: t("siteSettings.metaTitle") };

/** Site ids are UUIDs (contract, `Id`); anything else cannot be a site, so it is a 404 without asking the API. */
const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export default async function WebsiteSettingsPage({ params }: PageProps<"/websites/[id]/settings">) {
  const { id } = await params;
  const settings = UUID_RE.test(id) ? await getSiteSettings(id) : undefined;
  if (!settings) notFound();
  const { site, trackingKeys, privacy } = settings;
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
      <div className="grid grid-cols-1 gap-5 xl:grid-cols-2">
        <div className="flex flex-col gap-5">
          <GeneralCard
            siteId={site.id}
            name={site.name}
            timezone={site.timezone}
            reportingCurrency={site.reporting_currency}
            personalDataGuard={site.personal_data_guard}
          />
          <HostnamesCard siteId={site.id} hostnames={site.hostnames} />
        </div>
        <div className="flex flex-col gap-5">
          <TrackingKeyCard siteId={site.id} trackingKeys={trackingKeys} />
          <PrivacyCard retentionMonths={site.retention_months} />
          <LocationPrecisionCard siteId={site.id} precision={privacy.location_precision} />
          <ExclusionsCard siteId={site.id} paths={privacy.excluded_paths} ranges={privacy.excluded_ip_ranges} />
          <DntCard siteId={site.id} respectDnt={privacy.respect_dnt} />
          <OwnVisitsCard hostnames={site.hostnames} />
        </div>
        <div className="xl:col-span-2">
          <DangerZoneCard site={{ id: site.id, label }} />
        </div>
      </div>
    </PageShell>
  );
}

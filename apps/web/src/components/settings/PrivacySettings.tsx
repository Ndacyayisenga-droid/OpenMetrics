import type { Schemas } from "@openmetrics/api-client";
import { RetentionCard } from "@/components/settings/RetentionCard";
import { DntCard } from "@/components/websites/settings/DntCard";
import { ExclusionsCard } from "@/components/websites/settings/ExclusionsCard";
import { LocationPrecisionCard } from "@/components/websites/settings/LocationPrecisionCard";
import { OwnVisitsCard } from "@/components/websites/settings/OwnVisitsCard";
import { t } from "@/lib/messages";

/** A site's privacy settings, for Settings → Privacy. */
export interface SitePrivacySettings {
  siteId: string;
  name: string;
  retentionMonths: Schemas["RetentionMonths"];
  hostnames: string[];
  privacy: Schemas["SitePrivacy"];
  /** Owners and admins change the settings; other members see them read-only. */
  canManage: boolean;
}

/**
 * Settings → Privacy (docs/ARCHITECTURE.md section 12): the current website's retention, exclusions, own visits and
 * opt-out, Do-Not-Track and location precision. Each card saves on its own.
 */
export function PrivacySettings({ settings }: { settings: SitePrivacySettings | undefined }) {
  if (!settings) return <p className="text-sm text-muted-foreground">{t("privacySettings.noSite")}</p>;
  const { siteId, name, retentionMonths, hostnames, privacy, canManage } = settings;
  const readOnly = !canManage;
  return (
    <div className="flex flex-col gap-5">
      <div className="flex flex-col gap-1 text-[13px] text-muted-foreground">
        <p>{t("privacySettings.site", { name })}</p>
        {readOnly && <p className="text-foreground">{t("privacySettings.readOnly")}</p>}
      </div>
      <div className="grid grid-cols-1 gap-5 xl:grid-cols-2">
        <div className="flex flex-col gap-5">
          <RetentionCard key={`retention-${siteId}`} siteId={siteId} months={retentionMonths} readOnly={readOnly} />
          <LocationPrecisionCard
            key={`precision-${siteId}`}
            siteId={siteId}
            precision={privacy.location_precision}
            readOnly={readOnly}
          />
          <DntCard key={`dnt-${siteId}`} siteId={siteId} respectDnt={privacy.respect_dnt} readOnly={readOnly} />
        </div>
        <div className="flex flex-col gap-5">
          <ExclusionsCard
            key={`exclusions-${siteId}`}
            siteId={siteId}
            paths={privacy.excluded_paths}
            ranges={privacy.excluded_ip_ranges}
            readOnly={readOnly}
          />
          <OwnVisitsCard hostnames={hostnames} />
        </div>
      </div>
    </div>
  );
}

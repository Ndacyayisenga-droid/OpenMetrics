import Link from "next/link";
import { Panel } from "@/components/common/Panel";
import { t, type MessageKey } from "@/lib/messages";
import { DocsLink } from "@/components/common/DocsLink";
import { DOCS } from "@/lib/docs";

// The site's retention period comes from the API (`retention_months`, docs/ARCHITECTURE.md section 9.1); the other
// rows are the same for every site. Settings → Privacy changes the retention and the other privacy settings.
const rows: [MessageKey, MessageKey][] = [
  ["siteSettings.ipAddresses", "siteSettings.ipAddressesValue"],
  ["siteSettings.cookies", "siteSettings.cookiesValue"],
];

/** The site's data retention, in months: the API's default when not given. */
const DEFAULT_RETENTION_MONTHS = 24;

/** The privacy settings that apply to the site, read-only. */
export function PrivacyCard({
  retentionMonths = DEFAULT_RETENTION_MONTHS,
  manageHref,
}: {
  retentionMonths?: number;
  /** Settings → Privacy for this site, where the settings are changed. */
  manageHref?: string;
}) {
  const retention =
    retentionMonths === 1
      ? t("siteSettings.retentionValueOne")
      : t("siteSettings.retentionValue", { months: retentionMonths });
  return (
    <Panel title={t("siteSettings.privacy")}>
      <p className="-mt-2 mb-4 text-[13px] text-muted-foreground">{t("siteSettings.privacyText")}</p>
      <dl className="divide-y divide-border">
        <div className="flex items-center justify-between gap-4 py-2.5 text-sm">
          <dt className="text-muted-foreground">{t("siteSettings.retention")}</dt>
          <dd>{retention}</dd>
        </div>
        {rows.map(([label, value]) => (
          <div key={label} className="flex items-center justify-between gap-4 py-2.5 text-sm">
            <dt className="text-muted-foreground">{t(label)}</dt>
            <dd>{t(value)}</dd>
          </div>
        ))}
      </dl>
      <div className="mt-3 flex flex-wrap gap-x-4 gap-y-1 text-[13px]">
        {manageHref && (
          <Link href={manageHref} className="text-link underline underline-offset-2">
            {t("privacySettings.manage")}
          </Link>
        )}
        <DocsLink path={DOCS.privacy} className="text-link underline underline-offset-2">
          {t("siteSettings.privacyDocs")}
        </DocsLink>
      </div>
    </Panel>
  );
}

import Link from "next/link";
import { Panel } from "@/components/common/Panel";
import { t, type MessageKey } from "@/lib/messages";

// The site's retention period comes from the API (`retention_months`, docs/ARCHITECTURE.md section 9.1); the other
// rows are the same for every site until Settings → Privacy is complete (Phase 4).
const rows: [MessageKey, MessageKey][] = [
  ["siteSettings.location", "siteSettings.locationValue"],
  ["siteSettings.ipAddresses", "siteSettings.ipAddressesValue"],
  ["siteSettings.cookies", "siteSettings.cookiesValue"],
];

/** The site's data retention, in months: the API's default when not given. */
const DEFAULT_RETENTION_MONTHS = 24;

/** The privacy settings that apply to the site, read-only. */
export function PrivacyCard({ retentionMonths = DEFAULT_RETENTION_MONTHS }: { retentionMonths?: number }) {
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
      <Link href="/docs/privacy" className="mt-3 inline-block text-[13px] text-link underline underline-offset-2">
        {t("siteSettings.privacyDocs")}
      </Link>
    </Panel>
  );
}

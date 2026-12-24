import Link from "next/link";
import { Panel } from "@/components/common/Panel";
import { t, type MessageKey } from "@/lib/messages";

// Phase 1 has one privacy setup for every site (docs/ARCHITECTURE.md sections 9.1 and 15.1);
// per-site settings and `GET /sites/{id}/privacy` come in Phase 4.
const rows: [MessageKey, MessageKey][] = [
  ["siteSettings.retention", "siteSettings.retentionValue"],
  ["siteSettings.location", "siteSettings.locationValue"],
  ["siteSettings.ipAddresses", "siteSettings.ipAddressesValue"],
  ["siteSettings.cookies", "siteSettings.cookiesValue"],
];

/** The privacy defaults that apply to the site, read-only. */
export function PrivacyCard() {
  return (
    <Panel title={t("siteSettings.privacy")}>
      <p className="-mt-2 mb-4 text-[13px] text-muted-foreground">{t("siteSettings.privacyText")}</p>
      <dl className="divide-y divide-border">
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

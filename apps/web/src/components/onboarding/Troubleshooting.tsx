import Link from "next/link";
import type { ReactNode } from "react";
import { t, type MessageKey } from "@/lib/messages";
import { withSite } from "@/lib/search-params";

/** What onboarding needs to explain the common installation failures for one site. */
export interface TroubleshootingProps {
  siteId: string;
  /** The production tracking key, which the snippet must carry. */
  trackingKey: string | null;
  hostnames: readonly string[];
  /** The origin the script is loaded from. */
  scriptOrigin: string | null;
}

/**
 * The common reasons a first event does not arrive (wrong key, hostname, blocked script, proxy), each with what to
 * check and a link to the fix; shown while onboarding waits.
 */
export function Troubleshooting({ siteId, trackingKey, hostnames, scriptOrigin }: TroubleshootingProps) {
  const settings = withSite(`/websites/${siteId}/settings`, siteId);
  return (
    <details className="group rounded-lg border border-border px-4 py-3 text-[13px]">
      <summary className="cursor-pointer font-medium outline-none focus-visible:ring-3 focus-visible:ring-ring/50">
        {t("onboarding.trouble.title")}
      </summary>
      <ul className="mt-3 flex flex-col gap-3">
        <Item title="onboarding.trouble.keyTitle" href={settings} link="onboarding.trouble.keyLink">
          {trackingKey ? t("onboarding.trouble.key", { key: trackingKey }) : t("onboarding.noKey")}
        </Item>
        <Item title="onboarding.trouble.hostnameTitle" href={settings} link="onboarding.trouble.hostnameLink">
          {t("onboarding.trouble.hostname", { hostnames: hostnames.join(", ") })}
        </Item>
        <Item title="onboarding.trouble.blockedTitle" href="/docs/installation#content-security-policy" link="onboarding.trouble.blockedLink">
          {t("onboarding.trouble.blocked", { origin: scriptOrigin ?? "" })}
        </Item>
        <Item title="onboarding.trouble.proxyTitle" href="/docs/proxy#check" link="onboarding.trouble.proxyLink">
          {t("onboarding.trouble.proxy")}
        </Item>
        <Item title="onboarding.trouble.debugTitle" href="/docs/installation#debug" link="onboarding.trouble.debugLink">
          {t("onboarding.trouble.debug")}
        </Item>
      </ul>
    </details>
  );
}

function Item({ title, href, link, children }: { title: MessageKey; href: string; link: MessageKey; children: ReactNode }) {
  return (
    <li className="flex flex-col gap-0.5">
      <span className="font-medium">{t(title)}</span>
      <span className="text-muted-foreground">{children}</span>
      <Link href={href} className="w-fit text-link underline underline-offset-2">
        {t(link)}
      </Link>
    </li>
  );
}

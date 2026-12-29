import Link from "next/link";
import type { ReactNode } from "react";
import { DocsLink } from "@/components/common/DocsLink";
import { DOCS } from "@/lib/docs";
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
        <Item title="onboarding.trouble.blockedTitle" docs={DOCS.contentSecurityPolicy} link="onboarding.trouble.blockedLink">
          {t("onboarding.trouble.blocked", { origin: scriptOrigin ?? "" })}
        </Item>
        <Item title="onboarding.trouble.proxyTitle" docs={DOCS.proxyCheck} link="onboarding.trouble.proxyLink">
          {t("onboarding.trouble.proxy")}
        </Item>
        <Item title="onboarding.trouble.debugTitle" docs={DOCS.debug} link="onboarding.trouble.debugLink">
          {t("onboarding.trouble.debug")}
        </Item>
      </ul>
    </details>
  );
}

/** One problem with its fix, linking to a page of the app (`href`) or of the documentation site (`docs`). */
function Item({
  title,
  href,
  docs,
  link,
  children,
}: {
  title: MessageKey;
  href?: string;
  docs?: string;
  link: MessageKey;
  children: ReactNode;
}) {
  const className = "w-fit text-link underline underline-offset-2";
  return (
    <li className="flex flex-col gap-0.5">
      <span className="font-medium">{t(title)}</span>
      <span className="text-muted-foreground">{children}</span>
      {docs ? (
        <DocsLink path={docs} className={className}>
          {t(link)}
        </DocsLink>
      ) : (
        <Link href={href ?? "/"} className={className}>
          {t(link)}
        </Link>
      )}
    </li>
  );
}

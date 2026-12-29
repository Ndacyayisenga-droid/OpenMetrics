import type { Metadata } from "next";
import Link from "next/link";
import { ArrowRight, ArrowUpRight } from "lucide-react";
import { Panel } from "@/components/common/Panel";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { ApiKeysPanel } from "@/components/developers/ApiKeysPanel";
import { CodeSnippets } from "@/components/developers/CodeSnippets";
import { DocsLink } from "@/components/common/DocsLink";
import { STATS_OPERATIONS } from "@/components/docs/stats-api";
import { DOCS } from "@/lib/docs";
import { buttonVariants } from "@/components/ui/button";
import { getApiKeys } from "@/lib/data/api-keys";
import { getCurrentSite, getTrackingSnippets } from "@/lib/data/sites";
import { initLocale } from "@/lib/i18n/request-locale";
import { t, type MessageKey } from "@/lib/messages";
import { loadSiteParam, withSite } from "@/lib/search-params";
import { cn } from "@/lib/utils";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("nav.developers") };
}

const steps: MessageKey[] = ["devPage.qs1", "devPage.qs2", "devPage.qs3", "devPage.qs4", "devPage.qs5"];

/** Sending events, and the first Stats API endpoints; the reference lists them all. */
const endpoints = [
  { method: "POST", path: "/t/v1/events", description: "Send events from a browser or a server", href: DOCS.website },
  ...STATS_OPERATIONS.slice(0, 4).map((operation) => ({
    method: "GET",
    path: operation.path,
    description: operation.description,
    href: DOCS.statsApiEndpoints,
  })),
];

const methodStyle: Record<string, string> = {
  GET: "bg-blue-50 text-blue-600",
  POST: "bg-violet-50 text-violet-600",
};

function DocsSwitch() {
  return (
    <nav className="flex items-center gap-6 border-b border-border text-sm" aria-label={t("devPage.docs")}>
      <DocsLink path={DOCS.home} className="-mb-px border-b-2 border-violet-500 pb-2 text-violet-600">
        {t("devPage.docs")}
      </DocsLink>
      <DocsLink path={DOCS.statsApi} className="-mb-px flex items-center gap-1 border-b-2 border-transparent pb-2 text-muted-foreground hover:text-foreground">
        {t("devPage.apiReference")}
        <ArrowUpRight className="size-3.5" aria-hidden />
      </DocsLink>
    </nav>
  );
}

export default async function DevelopersPage({ searchParams }: PageProps<"/[lang]/developers">) {
  await initLocale();
  const site = await getCurrentSite((await loadSiteParam(searchParams)).site);
  const [snippets, apiKeys] = await Promise.all([site ? getTrackingSnippets(site.id) : null, getApiKeys()]);
  return (
    <PageShell>
      <PageHeader title={t("devPage.title")} subtitle={t("devPage.subtitle")} actions={<DocsSwitch />} />

      <section className="grid gap-5 xl:grid-cols-[1fr_1.4fr_1fr]">
        <Panel title={t("devPage.quickStart")} contentClassName="flex flex-1 flex-col">
          <ol className="flex flex-col gap-4">
            {steps.map((key, i) => (
              <li key={key} className="flex items-center gap-3.5">
                <span className="grid size-6 shrink-0 place-items-center rounded-full border border-violet-300 text-xs text-violet-600">
                  {i + 1}
                </span>
                <span className="text-sm text-foreground/85">{t(key)}</span>
              </li>
            ))}
          </ol>
          <DocsLink
            path={DOCS.home}
            className={cn(buttonVariants(), "mt-auto h-9 w-fit bg-violet-600 px-3 font-normal text-white hover:bg-violet-700 max-xl:mt-6")}
          >
            {t("devPage.fullDocs")}
            <ArrowRight className="size-4" aria-hidden />
          </DocsLink>
        </Panel>

        <CodeSnippets snippets={snippets} />

        <Panel title={t("devPage.endpoints")} contentClassName="flex flex-1 flex-col">
          <ul className="flex flex-col gap-4">
            {endpoints.map((e) => (
              <li key={`${e.method} ${e.path}`}>
                <DocsLink path={e.href} className="group flex items-start gap-3">
                  <span className={cn("mt-0.5 w-11 rounded px-1.5 py-0.5 text-center font-mono text-[11px]", methodStyle[e.method])}>
                    {e.method}
                  </span>
                  <span className="flex-1">
                    <span className="block font-mono text-[13px] break-all text-link">{e.path}</span>
                    <span className="block text-[13px] text-muted-foreground">{e.description}</span>
                  </span>
                  <ArrowRight className="mt-1 size-3.5 text-muted-foreground transition-transform group-hover:translate-x-0.5" aria-hidden />
                </DocsLink>
              </li>
            ))}
          </ul>
          <div className="mt-auto flex flex-col gap-2 pt-6">
            <Link href={withSite("/playground", site?.id ?? null, null)} className="flex w-fit items-center gap-1 text-[13px] text-link hover:underline">
              {t("devPage.tryPlayground")}
              <ArrowRight className="size-3.5" aria-hidden />
            </Link>
            <DocsLink path={DOCS.statsApi} className="flex w-fit items-center gap-1 text-[13px] text-link hover:underline">
              {t("devPage.viewApiDocs")}
              <ArrowRight className="size-3.5" aria-hidden />
            </DocsLink>
          </div>
        </Panel>
      </section>

      {apiKeys && <ApiKeysPanel organizationId={apiKeys.organizationId} keys={apiKeys.keys} canManage={apiKeys.canManage} />}
    </PageShell>
  );
}

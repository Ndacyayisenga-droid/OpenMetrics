import type { Metadata } from "next";
import { Suspense } from "react";
import { FileJson } from "lucide-react";
import { createLoader, parseAsInteger } from "nuqs/server";
import { EmptyState } from "@/components/common/EmptyState";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { PageSkeleton } from "@/components/common/PageSkeleton";
import { SchemaDetail } from "@/components/schemas/SchemaDetail";
import { getSchemaVersions } from "@/lib/data/schemas";
import { getCurrentOrganization, getCurrentSite } from "@/lib/data/sites";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";
import { roleAccess } from "@/lib/roles";
import { EVENT_NAME_RE } from "@/lib/schema-draft";
import { loadSiteParam } from "@/lib/search-params";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("schemas.title") };
}

/** `?version=<n>`: the version shown; the latest without it. */
const loadVersionParam = createLoader({ version: parseAsInteger });

export default async function SchemaPage({ params, searchParams }: PageProps<"/[lang]/schemas/[eventName]">) {
  await initLocale();
  const [{ eventName }, { site }, { version }] = await Promise.all([
    params,
    loadSiteParam(searchParams),
    loadVersionParam(searchParams),
  ]);
  return (
    <Suspense fallback={<PageSkeleton />}>
      <Schema selected={site} eventName={decodeURIComponent(eventName)} version={version} />
    </Suspense>
  );
}

async function Schema({ selected, eventName, version }: { selected: string | null; eventName: string; version: number | null }) {
  const [site, organization] = await Promise.all([getCurrentSite(selected), getCurrentOrganization()]);
  const versions = site && EVENT_NAME_RE.test(eventName) ? await getSchemaVersions(site.id, eventName) : null;
  return (
    <PageShell>
      <PageHeader title={eventName} subtitle={t("schemas.title")} />
      {site && versions ? (
        <SchemaDetail
          siteId={site.id}
          timezone={site.timezone}
          versions={versions}
          version={version ?? versions[0].version}
          canManage={roleAccess(organization?.role).canManageSite}
        />
      ) : (
        <EmptyState
          icon={FileJson}
          title={t("schemas.notFoundTitle")}
          description={site ? t("schemas.notFoundText", { name: eventName }) : t("schemas.noSite")}
          className="min-h-64"
        />
      )}
    </PageShell>
  );
}

import type { Metadata } from "next";
import { Suspense } from "react";
import { FileJson } from "lucide-react";
import { EmptyState } from "@/components/common/EmptyState";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { PageSkeleton } from "@/components/common/PageSkeleton";
import { SchemaEditor } from "@/components/schemas/SchemaEditor";
import { getSchemaVersions } from "@/lib/data/schemas";
import { getCurrentSite } from "@/lib/data/sites";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";
import { EVENT_NAME_RE, toDraft } from "@/lib/schema-draft";
import { loadSiteParam } from "@/lib/search-params";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("schemas.title") };
}

export default async function EditSchemaPage({ params, searchParams }: PageProps<"/[lang]/schemas/[eventName]/edit">) {
  await initLocale();
  const [{ eventName }, { site }] = await Promise.all([params, loadSiteParam(searchParams)]);
  return (
    <Suspense fallback={<PageSkeleton />}>
      <EditSchema selected={site} eventName={decodeURIComponent(eventName)} />
    </Suspense>
  );
}

async function EditSchema({ selected, eventName }: { selected: string | null; eventName: string }) {
  const site = await getCurrentSite(selected);
  const versions = site && EVENT_NAME_RE.test(eventName) ? await getSchemaVersions(site.id, eventName) : null;
  const latest = versions?.[0];
  return (
    <PageShell>
      <PageHeader title={t("schemas.editor.editTitle", { name: eventName })} subtitle={t("schemas.title")} />
      {site && latest ? (
        <SchemaEditor
          siteId={site.id}
          existing={latest.eventName}
          initial={{ eventName: latest.eventName, description: latest.description ?? "", properties: latest.properties.map(toDraft) }}
          notes={[t("schemas.editor.newVersion", { version: latest.version + 1 })]}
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

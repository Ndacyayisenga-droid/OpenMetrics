import type { Metadata } from "next";
import { Suspense } from "react";
import { FileJson } from "lucide-react";
import { createLoader, parseAsString } from "nuqs/server";
import { EmptyState } from "@/components/common/EmptyState";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { PageSkeleton } from "@/components/common/PageSkeleton";
import { SchemaEditor } from "@/components/schemas/SchemaEditor";
import { getObservedProperties } from "@/lib/data/schemas";
import { getCurrentSite } from "@/lib/data/sites";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";
import { EVENT_NAME_RE, MAX_PROPERTIES, suggestProperties } from "@/lib/schema-draft";
import { loadSiteParam } from "@/lib/search-params";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("schemas.editor.newTitle") };
}

/** `?event=<name>`: the event name to suggest the schema from, with the properties the site sent with it. */
const loadEventParam = createLoader({ event: parseAsString });

export default async function NewSchemaPage({ searchParams }: PageProps<"/[lang]/schemas/new">) {
  await initLocale();
  const [{ site }, { event }] = await Promise.all([loadSiteParam(searchParams), loadEventParam(searchParams)]);
  return (
    <Suspense fallback={<PageSkeleton />}>
      <NewSchema selected={site} eventName={event && EVENT_NAME_RE.test(event) ? event : null} />
    </Suspense>
  );
}

async function NewSchema({ selected, eventName }: { selected: string | null; eventName: string | null }) {
  const site = await getCurrentSite(selected);
  const observed = site && eventName ? await getObservedProperties(site.id, eventName) : [];
  const { properties, truncated } = suggestProperties(observed);
  const notes = [
    ...(eventName && observed.length > 0
      ? [t("schemas.editor.fromObserved", { count: observed.length, name: eventName })]
      : []),
    ...(truncated ? [t("schemas.editor.truncated", { max: MAX_PROPERTIES })] : []),
  ];
  return (
    <PageShell>
      <PageHeader title={t("schemas.editor.newTitle")} subtitle={t("schemas.subtitle")} />
      {site ? (
        <SchemaEditor
          siteId={site.id}
          existing={null}
          initial={{ eventName: eventName ?? "", description: "", properties }}
          notes={notes}
        />
      ) : (
        <EmptyState icon={FileJson} title={t("schemas.title")} description={t("schemas.noSite")} className="min-h-64" />
      )}
    </PageShell>
  );
}

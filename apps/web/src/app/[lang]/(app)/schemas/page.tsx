import type { Metadata } from "next";
import { Suspense } from "react";
import { FileJson } from "lucide-react";
import { EmptyState } from "@/components/common/EmptyState";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { PageSkeleton } from "@/components/common/PageSkeleton";
import { SchemasView } from "@/components/schemas/SchemasView";
import { getSchemasOverview } from "@/lib/data/schemas";
import { getCurrentOrganization, getCurrentSite } from "@/lib/data/sites";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";
import { roleAccess } from "@/lib/roles";
import { loadSiteParam } from "@/lib/search-params";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("schemas.title") };
}

export default async function SchemasPage({ searchParams }: PageProps<"/[lang]/schemas">) {
  await initLocale();
  const { site } = await loadSiteParam(searchParams);
  return (
    <Suspense fallback={<PageSkeleton />}>
      <Schemas selected={site} />
    </Suspense>
  );
}

async function Schemas({ selected }: { selected: string | null }) {
  const [site, organization] = await Promise.all([getCurrentSite(selected), getCurrentOrganization()]);
  const overview = site ? await getSchemasOverview(site.id) : null;
  return (
    <PageShell>
      <PageHeader title={t("schemas.title")} subtitle={t("schemas.subtitle")} />
      {site && overview ? (
        <SchemasView siteId={site.id} timezone={site.timezone} {...overview} canManage={roleAccess(organization?.role).canManageSite} />
      ) : (
        <EmptyState icon={FileJson} title={t("schemas.title")} description={t("schemas.noSite")} className="min-h-64" />
      )}
    </PageShell>
  );
}

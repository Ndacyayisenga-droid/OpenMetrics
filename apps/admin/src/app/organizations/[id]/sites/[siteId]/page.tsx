import type { Metadata } from "next";
import Link from "next/link";
import { Shell } from "@/components/Shell";
import { SupportOverviewView } from "@/components/SupportOverviewView";
import { adminApi, describeProblem } from "@/lib/api";
import { SUPPORT_RANGES, type SupportOverview, type SupportRange } from "@/lib/types";

export const metadata: Metadata = { title: "Site analytics" };

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * A site's analytics, only while the customer's support access grant covers it. Every load is a view the customer
 * sees in their audit log, so the page loads nothing until it is opened.
 */
export default async function SiteOverviewPage({ params, searchParams }: {
  params: Promise<{ id: string; siteId: string }>;
  searchParams: Promise<{ range?: string }>;
}) {
  const { id, siteId } = await params;
  const { range: asked } = await searchParams;
  const range: SupportRange = SUPPORT_RANGES.find((value) => value === asked) ?? "30d";
  const overview = UUID.test(id) && UUID.test(siteId)
    ? await adminApi<SupportOverview>("GET",
      `/internal/admin/v1/organizations/${id}/sites/${siteId}/overview?range=${range}`)
    : null;
  return (
    <Shell>
      {() => (
        <>
          <p>
            <Link href={UUID.test(id) ? `/organizations/${id}` : "/"}>← Organization</Link>
          </p>
          <h1>Site analytics</h1>
          <p className="muted">
            Read-only, with the customer&apos;s consent. Each view is recorded in the customer&apos;s audit log.
          </p>
          {overview === null ? (
            <p role="alert" className="notice error">Not a site ID.</p>
          ) : overview.ok ? (
            <SupportOverviewView overview={overview.data} organizationId={id} range={range} />
          ) : (
            <p role="alert" className="notice error">{describeProblem(overview.problem)}</p>
          )}
        </>
      )}
    </Shell>
  );
}

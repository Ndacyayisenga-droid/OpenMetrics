import type { Metadata } from "next";
import { ExportMenu } from "@/components/common/ExportMenu";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { SampleDataNotice } from "@/components/common/SampleData";
import { ReportsView } from "@/components/reports/ReportsView";
// TODO(P2-19, #104): Reports tabs from the stats API (Phase 2).
import { traffic } from "@/lib/dashboard-data";
import { t } from "@/lib/messages";

export const metadata: Metadata = { title: t("reportsPage.title") };

export default function ReportsPage() {
  return (
    <PageShell>
      <PageHeader
        title={t("reportsPage.title")}
        subtitle={t("reportsPage.subtitle")}
        actions={<ExportMenu rows={traffic.map((p) => ({ ...p }))} filename="open-metrics-traffic" />}
      />
      {/* TODO(P2-19, #104): remove once every tab uses the stats API. */}
      <SampleDataNotice />
      <ReportsView />
    </PageShell>
  );
}

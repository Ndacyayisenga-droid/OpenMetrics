import type { Metadata } from "next";
import { ExportMenu } from "@/components/common/ExportMenu";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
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
      <ReportsView />
    </PageShell>
  );
}

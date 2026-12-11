import type { Metadata } from "next";
import { LiveClock } from "@/components/common/LiveClock";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { ExplorerView } from "@/components/explorer/ExplorerView";
import { t } from "@/lib/messages";

export const metadata: Metadata = { title: t("explorerPage.title") };

export default function ExplorerPage() {
  return (
    <PageShell>
      <PageHeader title={t("explorerPage.title")} subtitle={t("explorerPage.subtitle")} actions={<LiveClock />} />
      <ExplorerView />
    </PageShell>
  );
}

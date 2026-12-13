import type { Metadata } from "next";
import { PageShell } from "@/components/common/PageHeader";
import { WebsitesView } from "@/components/websites/WebsitesView";
import { t } from "@/lib/messages";

export const metadata: Metadata = { title: t("websitesPage.title") };

export default function WebsitesPage() {
  return (
    <PageShell>
      <WebsitesView />
    </PageShell>
  );
}

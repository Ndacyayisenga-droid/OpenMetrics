import type { Metadata } from "next";
import { PageShell } from "@/components/common/PageHeader";
import { WebsitesView } from "@/components/websites/WebsitesView";
import { getWebsites } from "@/lib/data/sites";
import { t } from "@/lib/messages";

export const metadata: Metadata = { title: t("websitesPage.title") };

export default async function WebsitesPage() {
  const sites = await getWebsites();
  return (
    <PageShell>
      <WebsitesView sites={sites} />
    </PageShell>
  );
}

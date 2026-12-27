import type { Metadata } from "next";
import { PageShell } from "@/components/common/PageHeader";
import { WebsitesView } from "@/components/websites/WebsitesView";
import { getCurrentOrganization, getWebsites } from "@/lib/data/sites";
import { t } from "@/lib/messages";
import { roleAccess } from "@/lib/roles";

export const metadata: Metadata = { title: t("websitesPage.title") };

export default async function WebsitesPage() {
  const [sites, organization] = await Promise.all([getWebsites(), getCurrentOrganization()]);
  const { canManageSite, canManageOrganization } = roleAccess(organization?.role);
  return (
    <PageShell>
      <WebsitesView sites={sites} canAdd={canManageSite} canRemove={canManageOrganization} />
    </PageShell>
  );
}

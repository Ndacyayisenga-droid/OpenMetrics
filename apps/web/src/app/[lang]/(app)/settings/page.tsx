import type { Metadata } from "next";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import type { SitePrivacySettings } from "@/components/settings/PrivacySettings";
import { SettingsView } from "@/components/settings/SettingsView";
import { settingsTab } from "@/components/settings/tabs";
import { getSessionUser } from "@/lib/auth/session";
import { firstAuditPage } from "@/lib/data/audit-actions";
import { getDataManagement } from "@/lib/data/data-management";
import { getSecurity } from "@/lib/data/security";
import { getAccountProfile, getLegal } from "@/lib/data/me";
import { getNotificationPreferences } from "@/lib/data/notifications";
import { getSharedLinks } from "@/lib/data/shared-dashboards";
import { getCurrentOrganization, getCurrentSite, getSiteSettings } from "@/lib/data/sites";
import { getSupportAccess } from "@/lib/data/support-access";
import { getTeam } from "@/lib/data/team";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";
import { roleAccess } from "@/lib/roles";
import { loadSiteParam } from "@/lib/search-params";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("settingsPage.title") };
}

export default async function SettingsPage({ searchParams }: PageProps<"/[lang]/settings">) {
  await initLocale();
  const { tab } = await searchParams;
  const site = await getCurrentSite((await loadSiteParam(searchParams)).site);
  const [profile, sessionUser, legal, organization, settings, data] = await Promise.all([
    getAccountProfile(),
    getSessionUser(),
    getLegal(),
    getCurrentOrganization(),
    site ? getSiteSettings(site.id) : undefined,
    site ? getDataManagement(site) : undefined,
  ]);
  // The profile picture is the identity provider's, so it comes with the session, not with GET /api/v1/me.
  const account = sessionUser.picture ? { ...profile, picture: sessionUser.picture } : profile;
  // Owners and admins change a site's settings (the API's `canManageSite`).
  const { canManageSite: canManage, canManageMembers, canEditAnalysis, canManageOrganization } = roleAccess(organization?.role);
  const current = organization && { id: organization.id, name: organization.name, canRename: canManageOrganization };
  const audit = organization && {
    organizationId: organization.id,
    canRead: canManage,
    firstPage: canManage ? await firstAuditPage(organization.id) : null,
  };
  const privacy: SitePrivacySettings | undefined = settings && {
    siteId: settings.site.id,
    name: settings.site.name,
    retentionMonths: settings.site.retention_months,
    hostnames: settings.site.hostnames,
    privacy: settings.privacy,
    canManage,
  };
  const sharing = site && canManage ? { siteId: site.id, links: await getSharedLinks(site.id) } : undefined;
  const [team, security, notifications, support] = await Promise.all([
    organization ? getTeam(organization, canManageMembers) : undefined,
    getSecurity(organization),
    getNotificationPreferences(site, canEditAnalysis),
    getSupportAccess(organization),
  ]);
  return (
    <PageShell>
      <PageHeader title={t("settingsPage.title")} subtitle={t("settingsPage.subtitle")} />
      <SettingsView account={account} organization={current} privacy={privacy} data={data} audit={audit} sharing={sharing} team={team} security={security} notifications={notifications} support={support} legal={legal} tab={settingsTab(tab)} />
    </PageShell>
  );
}

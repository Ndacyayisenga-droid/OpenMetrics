"use client";

import { Blocks, ExternalLink, CodeXml, MessageSquare, Search, Webhook, type LucideIcon } from "lucide-react";
import { Panel } from "@/components/common/Panel";
import { SampleDataBadge } from "@/components/common/SampleData";
import { DeleteAccountCard } from "@/components/settings/DeleteAccountCard";
import { LanguageSettings } from "@/components/settings/language/LanguageSettings";
import { Avatar, AvatarFallback } from "@/components/ui/avatar";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { AuditLogSettings } from "@/components/settings/audit/AuditLogSettings";
import { DataSettings } from "@/components/settings/data/DataSettings";
import { LegalCard } from "@/components/settings/legal/LegalCard";
import { OrganizationCard } from "@/components/settings/OrganizationCard";
import { PrivacySettings, type SitePrivacySettings } from "@/components/settings/PrivacySettings";
import { SharingSettings } from "@/components/settings/sharing/SharingSettings";
import { SecuritySettings } from "@/components/settings/security/SecuritySettings";
import { SupportAccessSettings } from "@/components/settings/support/SupportAccessSettings";
import { TeamSettings } from "@/components/settings/team/TeamSettings";
import { NotificationSettings } from "@/components/settings/notifications/NotificationSettings";
import type { Schemas } from "@openmetrics/api-client";
import type { SettingsTab } from "@/components/settings/tabs";
import type { AuditPage } from "@/lib/data/audit-log";
import type { DataManagement } from "@/lib/data/data-management";
import type { NotificationPreferences } from "@/lib/data/notifications";
import type { Security } from "@/lib/data/security";
import type { SupportAccess } from "@/lib/data/support-access";
import type { Team } from "@/lib/data/team";
import type { AccountProfile, Legal } from "@/lib/data/types";
import { settingsMocks } from "@/lib/data/mock-only";
import { t, type MessageKey } from "@/lib/messages";

// Every tab but Integrations is backed by the API; see the TODO in src/lib/data/mock-only.ts.
const { integrations } = settingsMocks;

const tabs: { value: SettingsTab; labelKey: MessageKey }[] = [
  { value: "general", labelKey: "settingsPage.tabGeneral" },
  { value: "privacy", labelKey: "settingsPage.tabPrivacy" },
  { value: "data", labelKey: "settingsPage.tabData" },
  { value: "audit", labelKey: "settingsPage.tabAudit" },
  { value: "sharing", labelKey: "settingsPage.tabSharing" },
  { value: "team", labelKey: "settingsPage.tabTeam" },
  { value: "integrations", labelKey: "settingsPage.tabIntegrations" },
  { value: "notifications", labelKey: "settingsPage.tabNotifications" },
];

const integrationIcons: Record<string, LucideIcon> = {
  slack: MessageSquare,
  github: CodeXml,
  "search-console": Search,
  webhooks: Webhook,
};

function AccountCard({ account }: { account: AccountProfile }) {
  return (
    <Panel title={t("settingsPage.account")}>
      <div className="flex flex-col items-start gap-5 py-2 sm:flex-row sm:items-center">
        <Avatar className="size-16">
          <AvatarFallback className="bg-linear-to-br from-violet-400 to-indigo-400 text-2xl text-white">
            {account.initial}
          </AvatarFallback>
        </Avatar>
        <div className="flex flex-col gap-0.5">
          <p className="text-[15px] font-medium">{account.fullName}</p>
          <p className="text-[13px] text-muted-foreground">{account.email}</p>
        </div>
      </div>
      <div className="mt-4 flex flex-col gap-1 sm:ml-21">
        <a
          href={account.accountManagementUrl}
          target="_blank"
          rel="noopener noreferrer"
          className="flex items-center gap-1 text-[13px] text-link hover:underline"
        >
          {t("settingsPage.security")}
          <ExternalLink className="size-3.5" aria-hidden />
          <span className="sr-only">{t("common.opensInNewTab")}</span>
        </a>
        <p className="text-[13px] text-muted-foreground">{t("settingsPage.securityText")}</p>
      </div>
    </Panel>
  );
}

function IntegrationsCard() {
  return (
    <Panel title={t("settingsPage.integrations")} action={<SampleDataBadge />}>
      <ul className="grid gap-4 md:grid-cols-2">
        {integrations.map((i) => {
          const Icon = integrationIcons[i.id] ?? Blocks;
          return (
            <li key={i.id} className="flex items-center gap-4 rounded-lg border border-border p-4">
              <span className="grid size-9 place-items-center rounded-lg bg-muted text-foreground/70">
                <Icon className="size-[18px]" strokeWidth={1.75} aria-hidden />
              </span>
              <div className="flex-1">
                <p className="text-sm">{i.name}</p>
                <p className="text-[13px] text-muted-foreground">{i.description}</p>
              </div>
              {i.connected ? (
                <Badge className="rounded-full bg-emerald-50 font-normal text-emerald-700">{t("settingsPage.connected")}</Badge>
              ) : (
                <Button variant="outline" className="h-8 font-normal">{t("settingsPage.connect")}</Button>
              )}
            </li>
          );
        })}
      </ul>
    </Panel>
  );
}

export function SettingsView({
  account,
  organization,
  privacy,
  data,
  audit,
  sharing,
  team,
  security,
  notifications,
  support,
  legal,
  tab = "general",
}: {
  account: AccountProfile;
  /** The current organization's name and whether the user may rename it; undefined without an organization. */
  organization?: { id: string; name: string; canRename: boolean };
  /** The current website's privacy settings, or undefined without a website. */
  privacy?: SitePrivacySettings;
  /** The current website's exports, imports and deletions, or undefined without a website. */
  data?: DataManagement;
  /** The organization's audit log for owners and admins: its first page, or null when it could not be loaded. */
  audit?: { organizationId: string; canRead: boolean; firstPage: AuditPage | null };
  /** The current website's shared links for owners and admins (`null` when they could not be loaded). */
  sharing?: { siteId: string; links: readonly Schemas["SharedLink"][] | null };
  /** The organization's members and, for owners and admins, its open invitations; undefined without an organization. */
  team?: Team;
  /** The organization's two-factor requirement and the user's sessions; undefined where they are not loaded. */
  security?: Security;
  /** The user's notification channels and the current website's alerts; undefined where they are not loaded. */
  notifications?: NotificationPreferences;
  /** Support access grants and suspensions of the current organization; undefined without one. */
  support?: SupportAccess;
  /** The legal pages and the user's acceptance of the terms; undefined where they are not loaded. */
  legal?: Legal;
  tab?: SettingsTab;
}) {
  return (
    <Tabs defaultValue={tab} className="gap-6">
      <TabsList variant="line" className="h-10 w-full justify-start gap-8 overflow-x-auto border-b border-border px-0">
        {tabs.map((tab) => (
          <TabsTrigger
            key={tab.value}
            value={tab.value}
            className="flex-none px-0 text-sm font-normal data-active:text-violet-600 after:bg-violet-600!"
          >
            {t(tab.labelKey)}
          </TabsTrigger>
        ))}
      </TabsList>
      <TabsContent value="general" className="grid gap-5 xl:grid-cols-2">
        <AccountCard account={account} />
        {organization && <OrganizationCard key={organization.id} organization={organization} />}
        <LanguageSettings />
        {security && <SecuritySettings security={security} />}
        {support && <SupportAccessSettings support={support} />}
        {legal && <LegalCard legal={legal} />}
        <div className="xl:col-span-2">
          <DeleteAccountCard />
        </div>
      </TabsContent>
      <TabsContent value="privacy">
        <PrivacySettings settings={privacy} />
      </TabsContent>
      <TabsContent value="data">
        <DataSettings data={data} siteName={privacy?.name} canManage={privacy?.canManage ?? false} />
      </TabsContent>
      <TabsContent value="audit">
        <AuditLogSettings
          organizationId={audit?.organizationId}
          initial={audit?.firstPage ?? null}
          canRead={audit?.canRead ?? false}
        />
      </TabsContent>
      <TabsContent value="sharing">
        <SharingSettings
          siteId={privacy?.siteId}
          siteName={privacy?.name}
          links={sharing?.links ?? null}
          canManage={privacy?.canManage ?? false}
        />
      </TabsContent>
      <TabsContent value="team">
        <TeamSettings team={team} />
      </TabsContent>
      <TabsContent value="integrations">
        <IntegrationsCard />
      </TabsContent>
      <TabsContent value="notifications">
        <NotificationSettings preferences={notifications ?? { settings: null }} />
      </TabsContent>
    </Tabs>
  );
}

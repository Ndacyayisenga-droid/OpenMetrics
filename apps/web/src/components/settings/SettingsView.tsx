"use client";

import Link from "next/link";
import { useState } from "react";
import { ArrowRight, Blocks, ExternalLink, CodeXml, MessageSquare, Search, ShieldCheck, UserPlus, Webhook, type LucideIcon } from "lucide-react";
import { Panel } from "@/components/common/Panel";
import { SampleDataBadge } from "@/components/common/SampleData";
import { DeleteAccountCard } from "@/components/settings/DeleteAccountCard";
import { Avatar, AvatarFallback } from "@/components/ui/avatar";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Switch } from "@/components/ui/switch";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import type { AccountProfile } from "@/lib/data/types";
import { settingsMocks } from "@/lib/data/mock-only";
import { t, type MessageKey } from "@/lib/messages";

// Only the account and delete-account cards are backed by the API so far; see the TODOs in src/lib/data/mock-only.ts.
const { retentionOptions, teamMembers, integrations, notificationSettings } = settingsMocks;

const tabs: { value: string; labelKey: MessageKey }[] = [
  { value: "general", labelKey: "settingsPage.tabGeneral" },
  { value: "privacy", labelKey: "settingsPage.tabPrivacy" },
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

function ToggleRow({ id, label, defaultChecked }: { id: string; label: string; defaultChecked: boolean }) {
  return (
    <div className="flex items-center justify-between gap-4 py-1">
      <label htmlFor={id} className="text-sm">
        {label}
      </label>
      <Switch id={id} defaultChecked={defaultChecked} className="data-checked:bg-chart-1" />
    </div>
  );
}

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

function PrivacyCard({ extended = false }: { extended?: boolean }) {
  const [retention, setRetention] = useState<string>("14");
  return (
    <Panel title={t("settingsPage.privacy")} action={<SampleDataBadge />}>
      <div className="flex gap-4">
        <span className="grid size-9 shrink-0 place-items-center rounded-full bg-emerald-50 text-emerald-600">
          <ShieldCheck className="size-[18px]" strokeWidth={1.75} aria-hidden />
        </span>
        <div className="flex flex-1 flex-col gap-3">
          <ToggleRow id="anonymize-ip" label={t("settingsPage.anonymizeIp")} defaultChecked />
          {extended && (
            <>
              <ToggleRow id="respect-dnt" label={t("settingsPage.respectDnt")} defaultChecked />
              <ToggleRow id="cookieless" label={t("settingsPage.cookieless")} defaultChecked />
            </>
          )}
          <div className="flex items-center justify-between gap-4">
            <span className="text-sm" id="retention-label">{t("settingsPage.retention")}</span>
            <Select value={retention} onValueChange={(v) => setRetention(v ?? "14")}>
              <SelectTrigger className="h-8 w-32" aria-labelledby="retention-label">
                <SelectValue>{(v: string) => t("settingsPage.retentionMonths", { count: v })}</SelectValue>
              </SelectTrigger>
              <SelectContent>
                {retentionOptions.map((m) => (
                  <SelectItem key={m} value={String(m)}>
                    {t("settingsPage.retentionMonths", { count: m })}
                  </SelectItem>
                ))}
              </SelectContent>
            </Select>
          </div>
          <Link href="/docs" className="mt-2 flex items-center gap-1 text-[13px] text-link hover:underline">
            {t("settingsPage.privacyLink")}
            <ArrowRight className="size-3.5" aria-hidden />
          </Link>
        </div>
      </div>
    </Panel>
  );
}

function TeamCard() {
  return (
    <Panel
      title={t("settingsPage.team")}
      action={
        <span className="flex items-center gap-3">
          <SampleDataBadge />
          <Button variant="outline" className="h-8 font-normal">
            <UserPlus className="size-4" aria-hidden />
            {t("settingsPage.invite")}
          </Button>
        </span>
      }
    >
      <ul className="divide-y divide-border">
        {teamMembers.map((m) => (
          <li key={m.email} className="flex items-center gap-4 py-3.5">
            <Avatar className="size-9">
              <AvatarFallback className="bg-violet-100 text-sm text-violet-700">{m.name.charAt(0)}</AvatarFallback>
            </Avatar>
            <div className="flex-1">
              <p className="text-sm">{m.name}</p>
              <p className="text-[13px] text-muted-foreground">{m.email}</p>
            </div>
            <Badge variant="outline" className="font-normal text-muted-foreground">{m.role}</Badge>
          </li>
        ))}
      </ul>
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

function NotificationsCard() {
  return (
    <Panel title={t("settingsPage.notifications")} action={<SampleDataBadge />}>
      <div className="flex max-w-xl flex-col gap-3">
        {notificationSettings.map((n) => (
          <ToggleRow key={n.id} id={`notify-${n.id}`} label={n.label} defaultChecked={n.enabled} />
        ))}
      </div>
    </Panel>
  );
}

export function SettingsView({ account }: { account: AccountProfile }) {
  return (
    <Tabs defaultValue="general" className="gap-6">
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
        <PrivacyCard />
        <div className="xl:col-span-2">
          <DeleteAccountCard />
        </div>
      </TabsContent>
      <TabsContent value="privacy" className="grid gap-5 xl:grid-cols-2">
        <PrivacyCard extended />
      </TabsContent>
      <TabsContent value="team">
        <TeamCard />
      </TabsContent>
      <TabsContent value="integrations">
        <IntegrationsCard />
      </TabsContent>
      <TabsContent value="notifications">
        <NotificationsCard />
      </TabsContent>
    </Tabs>
  );
}

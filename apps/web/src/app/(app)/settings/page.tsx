import type { Metadata } from "next";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { SettingsView } from "@/components/settings/SettingsView";
import { getAccountProfile } from "@/lib/data/me";
import { t } from "@/lib/messages";

export const metadata: Metadata = { title: t("settingsPage.title") };

export default async function SettingsPage() {
  const account = await getAccountProfile();
  return (
    <PageShell>
      <PageHeader title={t("settingsPage.title")} subtitle={t("settingsPage.subtitle")} />
      <SettingsView account={account} />
    </PageShell>
  );
}

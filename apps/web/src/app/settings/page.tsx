import type { Metadata } from "next";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { SettingsView } from "@/components/settings/SettingsView";
import { t } from "@/lib/messages";

export const metadata: Metadata = { title: t("settingsPage.title") };

export default function SettingsPage() {
  return (
    <PageShell>
      <PageHeader title={t("settingsPage.title")} subtitle={t("settingsPage.subtitle")} />
      <SettingsView />
    </PageShell>
  );
}

import type { Metadata } from "next";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { GlossaryContent } from "@/components/docs/GlossaryContent";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("glossary.title") };
}

/** The metric glossary in the dashboard; the documentation site shows the same definitions (use/metrics). */
export default async function GlossaryPage() {
  await initLocale();
  return (
    <PageShell>
      <PageHeader title={t("glossary.title")} subtitle={t("glossary.subtitle")} />
      <GlossaryContent />
    </PageShell>
  );
}

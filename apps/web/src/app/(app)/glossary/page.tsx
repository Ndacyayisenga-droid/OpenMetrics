import type { Metadata } from "next";
import { PageHeader, PageShell } from "@/components/common/PageHeader";
import { GlossaryContent } from "@/components/docs/GlossaryContent";
import { t } from "@/lib/messages";

export const metadata: Metadata = { title: t("glossary.title") };

/** The Phase 1 metric glossary in the dashboard; the public documentation shows the same at /docs/glossary. */
export default function GlossaryPage() {
  return (
    <PageShell>
      <PageHeader title={t("glossary.title")} subtitle={t("glossary.subtitle")} />
      <GlossaryContent />
    </PageShell>
  );
}

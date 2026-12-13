import type { Metadata } from "next";
import { PageShell } from "@/components/common/PageHeader";
import { GoalsView } from "@/components/goals/GoalsView";
import { t } from "@/lib/messages";

export const metadata: Metadata = { title: t("goalsPage.title") };

export default function GoalsPage() {
  return (
    <PageShell>
      <GoalsView />
    </PageShell>
  );
}

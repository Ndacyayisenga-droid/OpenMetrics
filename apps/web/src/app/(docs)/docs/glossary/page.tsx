import type { Metadata } from "next";
import { GlossaryContent } from "@/components/docs/GlossaryContent";
import { t } from "@/lib/messages";

export const metadata: Metadata = { title: t("glossary.title") };

/** The metric glossary for anyone, the same as the dashboard's /glossary. */
export default function PublicGlossaryPage() {
  return (
    <div className="flex flex-col gap-7">
      <div>
        <h1 className="text-[28px] leading-tight font-medium">{t("glossary.title")}</h1>
        <p className="mt-2 text-[15px] text-muted-foreground">{t("glossary.subtitle")}</p>
      </div>
      <GlossaryContent />
    </div>
  );
}

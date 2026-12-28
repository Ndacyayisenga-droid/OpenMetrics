import type { Metadata } from "next";
import { GlossaryContent } from "@/components/docs/GlossaryContent";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("glossary.title") };
}

/** The metric glossary for anyone, the same as the dashboard's /glossary. */
export default async function PublicGlossaryPage() {
  await initLocale();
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

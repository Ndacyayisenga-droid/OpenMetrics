import type { Metadata } from "next";
import { ComingSoon } from "@/components/common/ComingSoon";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("nav.community") };
}

export default async function CommunityPage() {
  await initLocale();
  return <ComingSoon title={t("nav.community")} subtitle={t("communityPage.subtitle")} />;
}

import type { Metadata } from "next";
import { ComingSoon } from "@/components/common/ComingSoon";
import { t } from "@/lib/messages";

export const metadata: Metadata = { title: t("nav.community") };

export default function CommunityPage() {
  return <ComingSoon title={t("nav.community")} subtitle={t("communityPage.subtitle")} />;
}

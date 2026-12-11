import type { Metadata } from "next";
import { ComingSoon } from "@/components/common/ComingSoon";
import { t } from "@/lib/messages";

export const metadata: Metadata = { title: t("nav.documentation") };

export default function DocsPage() {
  return <ComingSoon title={t("nav.documentation")} subtitle={t("docsPage.subtitle")} />;
}

import type { Metadata } from "next";
import { ReportEmailLink } from "@/components/emails/ReportEmailLink";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("reportEmails.unsubscribeTitle"), referrer: "no-referrer" };
}

/** The unsubscribe link in every scheduled report email (`/emails/unsubscribe#token=…`); anyone with the link may open it. */
export default async function UnsubscribeReportEmailsPage() {
  await initLocale();
  return <ReportEmailLink kind="unsubscribe" />;
}

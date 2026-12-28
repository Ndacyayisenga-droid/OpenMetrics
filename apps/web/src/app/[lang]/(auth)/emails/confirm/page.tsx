import type { Metadata } from "next";
import { ReportEmailLink } from "@/components/emails/ReportEmailLink";
import { initLocale } from "@/lib/i18n/request-locale";
import { t } from "@/lib/messages";

export async function generateMetadata(): Promise<Metadata> {
  await initLocale();
  return { title: t("reportEmails.confirmTitle"), referrer: "no-referrer" };
}

/** The link in a report confirmation email (`/emails/confirm#token=…`); anyone with the link may open it. */
export default async function ConfirmReportEmailsPage() {
  await initLocale();
  return <ReportEmailLink kind="confirm" />;
}

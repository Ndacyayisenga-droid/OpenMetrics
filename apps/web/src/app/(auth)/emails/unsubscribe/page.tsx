import type { Metadata } from "next";
import { ReportEmailLink } from "@/components/emails/ReportEmailLink";
import { t } from "@/lib/messages";

export const metadata: Metadata = { title: t("reportEmails.unsubscribeTitle"), referrer: "no-referrer" };

/** The unsubscribe link in every scheduled report email (`/emails/unsubscribe#token=…`); anyone with the link may open it. */
export default function UnsubscribeReportEmailsPage() {
  return <ReportEmailLink kind="unsubscribe" />;
}

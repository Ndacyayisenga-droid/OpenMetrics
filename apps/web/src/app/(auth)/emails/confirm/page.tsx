import type { Metadata } from "next";
import { ReportEmailLink } from "@/components/emails/ReportEmailLink";
import { t } from "@/lib/messages";

export const metadata: Metadata = { title: t("reportEmails.confirmTitle"), referrer: "no-referrer" };

/** The link in a report confirmation email (`/emails/confirm#token=…`); anyone with the link may open it. */
export default function ConfirmReportEmailsPage() {
  return <ReportEmailLink kind="confirm" />;
}

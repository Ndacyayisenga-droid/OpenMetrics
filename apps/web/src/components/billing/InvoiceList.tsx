import type { Schemas } from "@openmetrics/api-client";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { formatLongDate, formatMinorUnits, t, type MessageKey } from "@/lib/messages";

const STATUS: Record<Schemas["Invoice"]["status"], MessageKey> = {
  draft: "billingPage.invoiceStatus.draft",
  open: "billingPage.invoiceStatus.open",
  paid: "billingPage.invoiceStatus.paid",
  uncollectible: "billingPage.invoiceStatus.uncollectible",
  void: "billingPage.invoiceStatus.void",
};

/** The organization's invoices from Stripe, newest first, with Stripe's page (to pay an open one) and the PDF. */
export function InvoiceList({ invoices }: { invoices: Schemas["Invoice"][] | null }) {
  if (invoices === null) return <p className="text-sm text-muted-foreground">{t("billingPage.invoicesFailed")}</p>;
  if (invoices.length === 0) return <p className="text-sm text-muted-foreground">{t("billingPage.noInvoices")}</p>;
  return (
    <Table aria-label={t("billingPage.invoices")}>
      <TableHeader>
        <TableRow>
          <TableHead scope="col">{t("billingPage.invoiceDate")}</TableHead>
          <TableHead scope="col">{t("billingPage.invoiceNumber")}</TableHead>
          <TableHead scope="col">{t("billingPage.invoiceStatus")}</TableHead>
          <TableHead scope="col" className="text-right">{t("billingPage.invoiceTotal")}</TableHead>
          <TableHead scope="col"><span className="sr-only">{t("billingPage.invoiceLinks")}</span></TableHead>
        </TableRow>
      </TableHeader>
      <TableBody>
        {invoices.map((invoice) => (
          <TableRow key={invoice.id}>
            <TableCell>{formatLongDate(invoice.created_at)}</TableCell>
            <TableCell>{invoice.number ?? "–"}</TableCell>
            <TableCell>{t(STATUS[invoice.status])}</TableCell>
            <TableCell className="text-right tabular-nums">{formatMinorUnits(invoice.total, invoice.currency)}</TableCell>
            <TableCell className="space-x-3 text-right">
              {invoice.hosted_invoice_url && (
                <a className="underline" href={invoice.hosted_invoice_url} target="_blank" rel="noopener noreferrer">
                  {invoice.status === "open" ? t("billingPage.invoicePay") : t("billingPage.invoiceView")}
                </a>
              )}
              {invoice.pdf_url && (
                <a className="underline" href={invoice.pdf_url} target="_blank" rel="noopener noreferrer">
                  {t("billingPage.invoicePdf")}
                </a>
              )}
            </TableCell>
          </TableRow>
        ))}
      </TableBody>
    </Table>
  );
}

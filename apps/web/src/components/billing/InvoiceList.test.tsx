import { render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { InvoiceList } from "@/components/billing/InvoiceList";
import { entitlementText } from "@/components/billing/PlanComparison";

describe("InvoiceList", () => {
  it("says when there are no invoices yet", () => {
    render(<InvoiceList invoices={[]} />);

    expect(screen.getByText("No invoices yet.")).toBeInTheDocument();
  });

  it("shows a draft without a number, links or a currency of its own", () => {
    render(
      <InvoiceList
        invoices={[
          {
            id: "in_1",
            number: null,
            status: "draft",
            created_at: "2027-01-11T09:31:00Z",
            total: 1000,
            currency: "jpy",
            hosted_invoice_url: null,
            pdf_url: null,
          },
        ]}
      />,
    );

    const row = within(screen.getByRole("table", { name: "Invoices" })).getAllByRole("row")[1]!;
    expect(within(row).getAllByRole("cell").map((cell) => cell.textContent)).toEqual(["Jan 11, 2027", "–", "Draft", "¥1,000", ""]);
    expect(within(row).queryByRole("link")).not.toBeInTheDocument();
  });
});

describe("entitlementText", () => {
  it("shows a limit, no limit, or not included", () => {
    expect(entitlementText({ included: true, limit: 1_000_000 })).toBe("1,000,000");
    expect(entitlementText({ included: true, limit: null })).toBe("No limit");
    expect(entitlementText({ included: false, limit: null })).toBe("Not included");
  });
});

import { render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { RevenuePanel } from "@/components/reports/RevenuePanel";
import { emptyRevenue } from "@/lib/data/revenue";
import type { RevenueData } from "@/lib/data/types";

const amounts = (gross: string, refunds: string, net: string) => ({ gross, refunds, net });

const revenue: RevenueData = {
  currency: "EUR",
  total: amounts("268.33", "24.00", "244.33"),
  revenueEvents: 8,
  refundEvents: 2,
  rates: { from: "2026-12-07", to: "2026-12-11" },
  currencies: [
    { currency: "ARS", ...amounts("10.00", "0.00", "10.00"), revenueEvents: 1, refundEvents: 0, unconvertedEvents: 1 },
    { currency: "JPY", ...amounts("1200", "0", "1200"), revenueEvents: 1, refundEvents: 0, unconvertedEvents: 0 },
    { currency: "USD", ...amounts("132.50", "5.00", "127.50"), revenueEvents: 4, refundEvents: 1, unconvertedEvents: 0 },
  ],
  days: [
    { date: "2026-12-07", ...amounts("140.00", "0.00", "140.00") },
    { date: "2026-12-08", ...amounts("128.33", "24.00", "104.33") },
  ],
  change: { gross: 10, refunds: null, net: -4.5 },
  comparedWith: "the previous period",
};

describe("RevenuePanel", () => {
  it("shows gross, refunds and net in the reporting currency", () => {
    render(<RevenuePanel data={revenue} />);

    const terms = screen.getAllByRole("term").map((term) => `${term.textContent} ${term.nextElementSibling?.textContent}`);
    expect(terms).toEqual(["Gross revenue €268.33↑ 10.0%", "Refunds €24.00", "Net revenue €244.33↓ 4.5%"]);
    expect(screen.getByText("↑ 10.0%")).toHaveAttribute("title", "the previous period");
    expect(screen.getByText("8 events with revenue, 2 refunds")).toBeInTheDocument();
  });

  it("lists the totals of each original currency in that currency", () => {
    render(<RevenuePanel data={revenue} />);

    const table = screen.getByRole("table", { name: "By original currency" });
    const rows = within(table).getAllByRole("row").slice(1).map((row) => row.textContent?.replace(/\u00a0/g, " "));
    expect(rows).toEqual(["ARSARS 10.00ARS 0.00ARS 10.001", "JPY¥1,200¥0¥1,2001", "USD$132.50$5.00$127.505"]);
  });

  it("says which rates converted the amounts, which were left out, and that it is not accounting", () => {
    render(<RevenuePanel data={revenue} />);

    expect(
      screen.getByText("Converted to EUR at the European Central Bank’s euro reference rates of each day (Dec 7, 2026 to Dec 11, 2026)."),
    ).toBeInTheDocument();
    expect(screen.getByText("1 events in ARS are not in the totals: there is no reference rate for their date.")).toBeInTheDocument();
    expect(screen.getAllByText(/are not in the totals/)).toHaveLength(1);
    expect(screen.getByText("Revenue figures are analytics, not accounting records.")).toBeInTheDocument();
  });

  it("says nothing was converted when every amount is in the reporting currency", () => {
    render(<RevenuePanel data={{ ...revenue, rates: null, currencies: [revenue.currencies[0]] }} />);

    expect(screen.getByText("All amounts are in EUR, so nothing was converted.")).toBeInTheDocument();
  });

  it("explains how to send revenue when there is none", () => {
    render(<RevenuePanel data={{ ...emptyRevenue, currency: "EUR" }} />);
    expect(screen.getByText("No revenue in this period")).toBeInTheDocument();

    render(<RevenuePanel data={emptyRevenue} />);
    expect(screen.getAllByText("No revenue in this period")).toHaveLength(2);
  });
});

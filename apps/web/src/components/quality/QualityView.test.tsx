import { render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { QualityView } from "@/components/quality/QualityView";
import type { DataQuality } from "@/lib/data/types";

const SITE = "site-1";

const quality = (change: Partial<DataQuality> = {}): DataQuality => ({
  from: "2026-12-20",
  to: "2026-12-26",
  totals: { stored: 900, warned: 20, rejected: 60, duplicates: 40 },
  events: [
    { eventName: "signup", stored: 100, warned: 20, rejected: 50, duplicates: 0 },
    { eventName: null, stored: 0, warned: 0, rejected: 10, duplicates: 0 },
    { eventName: "pageview", stored: 800, warned: 0, rejected: 0, duplicates: 40 },
  ],
  codes: [
    { outcome: "rejected", code: "schema_violation", count: 50 },
    { outcome: "warned", code: "value_truncated", count: 20 },
  ],
  days: [{ day: "2026-12-25", billable: 120, duplicates: 6, rejected: 4 }],
  ...change,
});

describe("QualityView", () => {
  it("shows the totals with their share of the received events", () => {
    // WHEN
    render(<QualityView siteId={SITE} environment={null} days={7} quality={quality()} />);

    // THEN: 1,000 received (900 stored, 60 rejected, 40 duplicates)
    const totals = screen.getByRole("region", { name: "Totals" });
    expect(within(totals).getByText("of 1,000 events received")).toBeInTheDocument();
    expect(within(totals).getByText("6.0% of the events received")).toBeInTheDocument();
    expect(within(totals).getByText("4.0% of the events received")).toBeInTheDocument();
    expect(within(totals).getByText("2.0% of the events received")).toBeInTheDocument();
    expect(screen.getByText("Dec 20, 2026 – Dec 26, 2026 (UTC days, by receipt)")).toBeInTheDocument();
  });

  it("lists each event name with its problems and links it to the Explorer", () => {
    // WHEN
    render(<QualityView siteId={SITE} environment="staging" days={7} quality={quality()} />);

    // THEN
    const table = screen.getAllByRole("table")[0];
    const rows = within(table).getAllByRole("row").slice(1);
    expect(rows.map((row) => within(row).getAllByRole("cell").map((cell) => cell.textContent))).toEqual([
      // 150 received: 100 stored, 50 rejected; warnings are among the stored.
      ["signup", "100", "20 (13.3%)", "50 (33.3%)", "0"],
      ["(no name)", "0", "0", "10 (100.0%)", "0"],
      ["pageview", "800", "0", "0", "40 (4.8%)"],
    ]);
    expect(within(rows[0]).getByRole("link", { name: "signup" })).toHaveAttribute(
      "href",
      `/explorer?site=${SITE}&environment=staging&event=signup`,
    );
    expect(within(rows[1]).queryByRole("link")).toBeNull();
  });

  it("lists the reason codes and the metered days", () => {
    // WHEN
    render(<QualityView siteId={SITE} environment={null} days={7} quality={quality()} />);

    // THEN
    const [, codes, days] = screen.getAllByRole("table");
    expect(within(codes).getAllByRole("row").slice(1).map((row) => row.textContent)).toEqual([
      "schema_violationRejected50",
      "value_truncatedWarned20",
    ]);
    expect(within(days).getAllByRole("row")[1].textContent).toBe("Dec 25, 2026120" + "6 (4.6%)" + "4 (3.1%)");
  });

  it("marks the range and keeps the site and environment in its links", () => {
    // WHEN
    render(<QualityView siteId={SITE} environment="staging" days={14} quality={quality()} />);

    // THEN
    const range = screen.getByRole("navigation", { name: "Range" });
    expect(within(range).getByRole("link", { name: "14 days" })).toHaveAttribute("aria-current", "page");
    expect(within(range).getByRole("link", { name: "7 days" })).not.toHaveAttribute("aria-current");
    expect(within(range).getByRole("link", { name: "7 days" })).toHaveAttribute("href", `/quality?site=${SITE}&environment=staging`);
    expect(within(range).getByRole("link", { name: "Today" })).toHaveAttribute("href", `/quality?site=${SITE}&environment=staging&days=1`);
  });

  it("says when there are no events, no diagnostics and no metered days", () => {
    // WHEN
    render(
      <QualityView
        siteId={SITE}
        environment={null}
        days={1}
        quality={quality({ totals: { stored: 0, warned: 0, rejected: 0, duplicates: 0 }, events: [], codes: [], days: [] })}
      />,
    );

    // THEN
    expect(screen.getByText("No events in this range")).toBeInTheDocument();
    expect(screen.getByText("Nothing rejected or warned")).toBeInTheDocument();
    expect(screen.getByText("No closed day of this range has been metered yet.")).toBeInTheDocument();
    expect(screen.getByRole("region", { name: "Totals" }).textContent).toContain("0.0% of the events received");
    expect(screen.queryByRole("table")).toBeNull();
  });
});

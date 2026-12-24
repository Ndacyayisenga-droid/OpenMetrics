import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { TrafficOverviewCard } from "@/components/dashboard/TrafficOverviewCard";

const tableRows = () =>
  [...screen.getByRole("table").querySelectorAll("tr")].map((row) => [...row.children].map((cell) => cell.textContent));

describe("TrafficOverviewCard", () => {
  it("adds the comparison to the legend and to the data table, point by point", () => {
    render(
      <TrafficOverviewCard
        data={[
          { date: "2026-12-08", visitors: 1200, pageviews: 3400, previous: { date: "2026-12-01", visitors: 1000, pageviews: 3000 } },
          // A comparison cut to the retention limit has fewer points than the range.
          { date: "2026-12-09", visitors: 1300, pageviews: 3500 },
        ]}
      />,
    );

    expect(screen.getAllByRole("listitem").map((item) => item.textContent)).toEqual(["Visitors", "Pageviews", "Visitors, compared"]);
    expect(tableRows()).toEqual([
      ["Date", "Visitors", "Pageviews", "Compared date", "Visitors, compared", "Pageviews, compared"],
      ["Dec 8", "1,200", "3,400", "Dec 1", "1,000", "3,000"],
      ["Dec 9", "1,300", "3,500", "–", "–", "–"],
    ]);
  });

  it("shows only the range without a comparison", () => {
    render(<TrafficOverviewCard data={[{ date: "2026-12-08", visitors: 1200, pageviews: 3400 }]} />);

    expect(screen.getAllByRole("listitem").map((item) => item.textContent)).toEqual(["Visitors", "Pageviews"]);
    expect(tableRows()).toEqual([
      ["Date", "Visitors", "Pageviews"],
      ["Dec 8", "1,200", "3,400"],
    ]);
  });
});

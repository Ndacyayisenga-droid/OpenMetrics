import { render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { ChartDataTable } from "@/components/common/ChartDataTable";
import { TrendChart } from "@/components/common/TrendChart";

describe("ChartDataTable", () => {
  it("names the table after the chart and gives every row its date as the header", () => {
    render(
      <ChartDataTable
        caption="Traffic Overview"
        columns={["Date", "Visitors", "Pageviews"]}
        rows={[
          ["Dec 1", "10", "25"],
          ["Dec 2", "12", "30"],
        ]}
      />,
    );

    const table = screen.getByRole("table", { name: "Traffic Overview" });
    expect(within(table).getAllByRole("columnheader").map((cell) => cell.textContent)).toEqual(["Date", "Visitors", "Pageviews"]);
    expect(within(table).getAllByRole("rowheader").map((cell) => cell.textContent)).toEqual(["Dec 1", "Dec 2"]);
    expect(within(table).getAllByRole("cell").map((cell) => cell.textContent)).toEqual(["10", "25", "12", "30"]);
  });
});

describe("TrendChart", () => {
  it("lists its values in a table named after the chart, formatted like the tooltip", () => {
    render(
      <TrendChart
        label="Goal Overview"
        data={[
          { date: "2026-12-01", completions: 1200, rate: 4.25 },
          { date: "2026-12-02T14:00", completions: 900, rate: 3.5 },
        ]}
        series={[
          { key: "completions", label: "Completions", color: "red" },
          { key: "rate", label: "Conversion rate", color: "blue", format: (v) => `${v}%` },
        ]}
        yTicks={[0, 2000]}
        yFormat={String}
      />,
    );

    const table = screen.getByRole("table", { name: "Goal Overview" });
    const rows = within(table).getAllByRole("row").map((row) => [...row.children].map((cell) => cell.textContent));
    expect(rows).toEqual([
      ["Date", "Completions", "Conversion rate"],
      ["Dec 1", "1,200", "4.25%"],
      ["Dec 2, 14:00", "900", "3.5%"],
    ]);
  });
});

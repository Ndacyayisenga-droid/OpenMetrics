import { render, screen, within } from "@testing-library/react";
import { NuqsTestingAdapter } from "nuqs/adapters/testing";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import { EngagementTab } from "@/components/reports/EngagementTab";
import { emptyEngagement } from "@/lib/data/stats";
import type { EngagementData, PageStats } from "@/lib/data/types";

const home: PageStats = { page: "/", entries: 1200, bounceRate: 37.5, exits: 800, pageviews: 2400, timeOnPage: 47, scrollDepth: 58 };
const docs: PageStats = { page: "/docs", entries: 0, bounceRate: null, exits: 900, pageviews: 1300, timeOnPage: null, scrollDepth: null };

const data: EngagementData = {
  range: { from: "2026-12-01", to: "2026-12-07", timezone: "UTC" },
  visitDuration: { value: 154, change: 8.4, changeUnit: "percent" },
  bounceRate: { value: 41.2, change: 3.5, changeUnit: "points" },
  viewsPerVisit: { value: 2.9, change: null, changeUnit: "percent" },
  pages: { entries: [home, docs], exits: [docs, home], pageviews: [home, docs] },
};

const cells = (name: string) =>
  within(screen.getByRole("row", { name: new RegExp(`^${name.replace("/", "\\/")} `) })).getAllByRole("cell").map((cell) => cell.textContent);

describe("EngagementTab", () => {
  it("shows visit duration, bounce rate and views per visit, a rising bounce rate in red", () => {
    // GIVEN
    render(<EngagementTab data={data} />, { wrapper: NuqsTestingAdapter });

    // THEN
    expect(screen.getByText("2m 34s")).toBeInTheDocument();
    expect(screen.getByText("41.2%")).toBeInTheDocument();
    expect(screen.getByText("2.90")).toBeInTheDocument();
    expect(screen.getByText("↑ 8.4%")).toHaveClass("text-success");
    expect(screen.getByText("↑ 3.5 pp")).toHaveClass("text-destructive");
    expect(screen.getAllByText(/^[↑↓]/)).toHaveLength(2);
  });

  it("lists entry pages, then exit pages and time on page on their tabs", async () => {
    // GIVEN
    render(<EngagementTab data={data} />, { wrapper: NuqsTestingAdapter });

    // THEN
    expect(screen.getAllByRole("columnheader").map((header) => header.textContent)).toEqual(["Page", "Entries", "Bounce rate"]);
    expect(cells("/")).toEqual(["1,200", "37.5%"]);
    expect(cells("/docs")).toEqual(["0", "–"]);

    // WHEN
    await userEvent.click(screen.getByRole("tab", { name: "Exit pages" }));

    // THEN
    expect(screen.getAllByRole("rowheader").map((header) => header.textContent)).toEqual(["/docs", "/"]);
    expect(cells("/docs")).toEqual(["900"]);

    // WHEN
    await userEvent.click(screen.getByRole("tab", { name: "Time on page" }));

    // THEN
    expect(cells("/")).toEqual(["2,400", "47s", "58.0%"]);
    expect(cells("/docs")).toEqual(["1,300", "–", "–"]);
  });

  it("shows dashes and no data without any", () => {
    // GIVEN
    render(<EngagementTab data={emptyEngagement} />, { wrapper: NuqsTestingAdapter });

    // THEN
    expect(screen.getAllByText("–")).toHaveLength(3);
    expect(screen.getByText("No data for this period")).toBeInTheDocument();
  });
});

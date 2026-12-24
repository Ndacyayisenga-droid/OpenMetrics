import { render, screen, within } from "@testing-library/react";
import { NuqsTestingAdapter } from "nuqs/adapters/testing";
import { describe, expect, it } from "vitest";
import { ReportsView } from "@/components/reports/ReportsView";
import { emptyGoals } from "@/lib/data/goals";
import { emptyRevenue } from "@/lib/data/revenue";
import { emptyAcquisition, emptyEngagement, emptyLocations, emptyOverview } from "@/lib/data/stats";
import type { AcquisitionData, OverviewData, StatMetric } from "@/lib/data/types";
import { t } from "@/lib/messages";

function stat(id: StatMetric["id"], labelKey: StatMetric["labelKey"], value: number, change: number | null): StatMetric {
  return {
    id,
    labelKey,
    glossary: "visitors",
    value,
    format: "number",
    lowerIsBetter: false,
    change,
    comparedWith: change === null ? null : "the previous period",
    tone: "violet",
    trend: [],
  };
}

const overview: OverviewData = {
  range: { from: "2026-12-01", to: "2026-12-02", timezone: "UTC" },
  stats: [stat("visitors", "stats.visitors", 1234, 12.5), stat("pageviews", "stats.pageviews", 5678, null)],
  traffic: [
    { date: "2026-12-01", visitors: 600, pageviews: 2800 },
    { date: "2026-12-02", visitors: 634, pageviews: 2878 },
  ],
};

const acquisition: AcquisitionData = {
  ...emptyAcquisition,
  breakdowns: {
    ...emptyAcquisition.breakdowns,
    channel: [
      { value: "organic_search", visitors: 75, pageviews: 90, share: 75 },
      { value: "direct", visitors: 25, pageviews: 30, share: 25 },
    ],
  },
};

function renderOverview(data: OverviewData, channels: AcquisitionData = acquisition) {
  return render(
    <ReportsView
      overview={data}
      annotations={[]}
      acquisition={channels}
      engagement={emptyEngagement}
      locations={emptyLocations}
      conversions={emptyGoals}
      revenue={emptyRevenue}
    />,
    { wrapper: NuqsTestingAdapter },
  );
}

describe("Reports → Overview", () => {
  it("shows the site's numbers, traffic and channels, and no sample data", () => {
    // GIVEN
    renderOverview(overview);

    // THEN
    expect(screen.getByText("1,234")).toBeInTheDocument();
    expect(screen.getByText("5,678")).toBeInTheDocument();
    expect(screen.getByText(/12\.5%/)).toBeInTheDocument();
    const traffic = screen.getByRole("table", { name: /traffic/i });
    expect(within(traffic).getAllByRole("row")).toHaveLength(3);
    expect(screen.getByText("Organic search")).toBeInTheDocument();
    expect(screen.getByText("75.0%")).toBeInTheDocument();
    expect(screen.queryByText(/sample data/i)).not.toBeInTheDocument();
  });

  it("says there is no data yet without stats, traffic or channels", () => {
    // GIVEN
    const { container } = renderOverview(emptyOverview, emptyAcquisition);

    // THEN
    const overviewTab = container.querySelector<HTMLElement>("[role=tabpanel]")!;
    expect(within(overviewTab).getAllByText(t("empty.noData.title"))).toHaveLength(2);
    expect(within(overviewTab).queryByText("Visitors")).not.toBeInTheDocument();
    expect(overviewTab.querySelectorAll("section")).toHaveLength(1);
  });
});

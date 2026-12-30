import { render, screen, within } from "@testing-library/react";
import { NuqsTestingAdapter } from "nuqs/adapters/testing";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { ReportsView } from "@/components/reports/ReportsView";
import { reportsTab } from "@/components/reports/tabs";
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
    changeUnit: "percent",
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

vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh: vi.fn() }) }));
vi.mock("@/lib/data/report-actions", () => ({
  saveReport: vi.fn(),
  deleteReport: vi.fn(),
  previewReport: vi.fn(() => new Promise(() => {})),
}));
vi.mock("@/lib/data/report-schedule-actions", () => ({ saveReportSchedule: vi.fn(), deleteReportSchedule: vi.fn() }));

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

describe("Reports tabs", () => {
  const custom = {
    id: "report-1",
    name: "Visitors by country",
    definition: { type: "breakdown" as const, dimension: "country" as const, metrics: ["visitors" as const], range: { preset: "30d" as const }, chart: "bar" as const },
    editable: true,
    created_at: "2026-12-27T10:00:00Z",
    updated_at: "2026-12-27T10:00:00Z",
  };

  function renderTabs(props: Partial<Parameters<typeof ReportsView>[0]>) {
    return render(
      <ReportsView
        siteId="site-1"
        overview={overview}
        annotations={[]}
        acquisition={acquisition}
        engagement={emptyEngagement}
        locations={emptyLocations}
        conversions={emptyGoals}
        revenue={emptyRevenue}
        reports={[custom]}
        {...props}
      />,
      { wrapper: NuqsTestingAdapter },
    );
  }

  it("takes the tab of the link, and the Email reports tab only for those who see the schedules", () => {
    expect(reportsTab("engagement", false)).toBe("engagement");
    expect(reportsTab("email", true)).toBe("email");
    expect(reportsTab("email", false)).toBe("overview");
    expect(reportsTab("nonsense", true)).toBe("overview");
    expect(reportsTab(["custom", "engagement"], true)).toBe("overview");
    expect(reportsTab(undefined, true)).toBe("overview");
  });

  it("shows the Email reports tab with the schedules, and none without them", () => {
    // GIVEN
    const { unmount } = renderTabs({ schedules: [], tab: "email" });

    // THEN
    expect(screen.getByRole("tab", { name: "Email reports" })).toHaveAttribute("aria-selected", "true");
    expect(screen.getByRole("form", { name: "New email report" })).toBeInTheDocument();
    unmount();

    // WHEN
    renderTabs({});

    // THEN
    expect(screen.queryByRole("tab", { name: "Email reports" })).not.toBeInTheDocument();
    expect(screen.getByRole("tab", { name: "Overview" })).toHaveAttribute("aria-selected", "true");
  });

  it("opens the custom report that the link names", () => {
    // GIVEN
    renderTabs({ tab: "custom", reportId: "report-1" });

    // THEN
    expect(screen.getByRole("tab", { name: "Custom" })).toHaveAttribute("aria-selected", "true");
    expect(screen.getByDisplayValue("Visitors by country")).toBeInTheDocument();
  });

  it("exports the open tab's rows, and offers no export on the Custom tab", async () => {
    const user = userEvent.setup();
    const created: Blob[] = [];
    vi.spyOn(URL, "createObjectURL").mockImplementation((blob) => {
      created.push(blob as Blob);
      return "blob:x";
    });
    vi.spyOn(URL, "revokeObjectURL").mockImplementation(() => {});
    vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(() => {});
    renderTabs({});

    await user.click(screen.getByRole("tab", { name: t("reportsPage.tabAcquisition") }));
    await user.click(screen.getByRole("button", { name: t("common.export") }));
    await user.click(await screen.findByRole("menuitem", { name: t("common.exportCsv") }));

    expect(await created[0]!.text()).toBe(
      [
        "dimension,value,label,visitors,pageviews,share",
        '"channel","organic_search","organic_search","75","90","75"',
        '"channel","direct","direct","25","30","25"',
      ].join("\n"),
    );

    await user.click(screen.getByRole("tab", { name: t("reportsPage.tabCustom") }));
    expect(screen.queryByRole("button", { name: t("common.export") })).not.toBeInTheDocument();
    vi.restoreAllMocks();
  });
});

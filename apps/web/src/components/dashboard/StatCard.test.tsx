import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeAll, describe, expect, it, vi } from "vitest";
import { StatCard } from "@/components/dashboard/StatCard";
import { getDashboardData } from "@/lib/data/stats";
import type { StatMetric } from "@/lib/data/types";

// The sparkline is decorative (aria-hidden) and jsdom cannot lay out charts.
vi.mock("@/components/dashboard/Sparkline", () => ({ Sparkline: () => null }));

const metric: StatMetric = {
  id: "pageviews",
  labelKey: "stats.pageviews",
  glossary: "pageviews",
  value: 48750,
  format: "number",
  lowerIsBetter: false,
  change: 12.5,
  changeUnit: "percent",
  comparedWith: "the previous period",
  tone: "violet",
  trend: [1, 2, 3, 4],
};

describe("StatCard", () => {
  it("shows the metric label as a heading", () => {
    render(<StatCard metric={metric} />);

    expect(screen.getByRole("heading", { name: "Pageviews" })).toBeInTheDocument();
  });

  it("formats the value with thousands separators", () => {
    render(<StatCard metric={metric} />);

    expect(screen.getByText("48,750")).toBeInTheDocument();
  });

  it("shows the change with one decimal place and an explanatory title", () => {
    render(<StatCard metric={metric} />);

    const change = screen.getByText("+12.5%");
    expect(change).toHaveAttribute("title", "+12.5% compared to the previous period");
  });

  it("shows a drop with a minus sign and no change without a sign", () => {
    const { unmount } = render(<StatCard metric={{ ...metric, change: -3 }} />);
    expect(screen.getByText("−3.0%")).toHaveAttribute("title", "−3.0% compared to the previous period");
    expect(screen.getByText("−3.0%")).toHaveClass("text-destructive");
    unmount();

    render(<StatCard metric={{ ...metric, change: 0 }} />);
    expect(screen.getByText("0.0%")).toHaveClass("text-muted-foreground");
    expect(screen.getByText("0.0%").querySelector("svg")).toBeNull();
  });

  it("shows no change without a comparison, and names a custom one", () => {
    const { unmount } = render(<StatCard metric={{ ...metric, change: null, comparedWith: null }} />);
    expect(screen.queryByText(/%$/)).not.toBeInTheDocument();
    unmount();

    render(<StatCard metric={{ ...metric, comparedWith: "Nov 1 – Nov 30" }} />);
    expect(screen.getByText("+12.5%")).toHaveAttribute("title", "+12.5% compared to Nov 1 – Nov 30");
  });

  it("shows a percentage, colours a rise as bad news where lower is better, and a dash without a value", () => {
    const bounceRate: StatMetric = {
      ...metric,
      id: "bounceRate",
      labelKey: "stats.bounceRate",
      glossary: "bounce-rate",
      value: 41.2,
      format: "percent",
      lowerIsBetter: true,
      change: 3,
      changeUnit: "points",
    };
    const { unmount } = render(<StatCard metric={bounceRate} />);
    expect(screen.getByText("41.2%")).toBeInTheDocument();
    // A rate changes in percentage points, and a rise is the bad news.
    expect(screen.getByText("+3.0 pp")).toHaveClass("text-destructive");
    unmount();

    const fallen = render(<StatCard metric={{ ...bounceRate, change: -3 }} />);
    expect(screen.getByText("−3.0 pp")).toHaveClass("text-success");
    fallen.unmount();

    render(<StatCard metric={{ ...bounceRate, value: null, change: 0 }} />);
    expect(screen.getByText("–")).toBeInTheDocument();
  });

  it("explains the metric in a popover opened from the info button, linking to its glossary entry", async () => {
    render(<StatCard metric={metric} />);

    await userEvent.click(screen.getByRole("button", { name: "About Pageviews" }));

    expect(await screen.findByText(/Number of distinct events named pageview\./)).toBeVisible();
    expect(screen.getByRole("link", { name: "Pageviews" })).toHaveAttribute("href", "/glossary#pageviews");
  });
});

describe("dashboard stat cards", () => {
  // The cards as the dashboard builds them, from the mock API.
  let stats: StatMetric[] = [];
  beforeAll(async () => {
    ({ stats } = await getDashboardData("0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01"));
  });

  // ARCHITECTURE.md section 4.3: the cards must match the metric definitions.
  it("use the metric labels of the definitions", () => {
    for (const metric of stats) render(<StatCard metric={metric} />);

    expect(screen.getAllByRole("heading").map((h) => h.textContent)).toEqual([
      "Visitors",
      "Visits",
      "Pageviews",
      "Bounce rate",
      "Visit duration",
      "Views per visit",
      "Average daily visitors",
      // The mock site has goals, so their conversions take the place of Custom events.
      "Conversions",
    ]);
  });

  it("say that Visitors counts a returning person once per day", async () => {
    render(<StatCard metric={stats[0]} />);

    await userEvent.click(screen.getByRole("button", { name: "About Visitors" }));

    expect(await screen.findByText(/counts three times/)).toBeVisible();
  });

  it("link each card to its own glossary entry", () => {
    expect(stats.map((s) => s.glossary)).toEqual([
      "visitors",
      "visits",
      "pageviews",
      "bounce-rate",
      "visit-duration",
      "views-per-visit",
      "average-daily-visitors",
      "conversions",
    ]);
  });

  it("keep average daily visitors consistent with visitors over 30 days", () => {
    const visitors = stats.find((s) => s.id === "visitors")!;
    const average = stats.find((s) => s.id === "avgDailyVisitors")!;
    expect(average.value).toBe(Math.round((visitors.value! / 30) * 10) / 10);
    expect(visitors.trend).toHaveLength(30);
  });
});

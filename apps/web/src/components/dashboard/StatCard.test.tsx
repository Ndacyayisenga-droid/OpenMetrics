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
  change: 12.5,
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
    expect(change).toHaveAttribute("title", "+12.5% compared to previous period");
  });

  it("shows a drop with a minus sign and no change without a sign", () => {
    const { unmount } = render(<StatCard metric={{ ...metric, change: -3 }} />);
    expect(screen.getByText("−3.0%")).toHaveAttribute("title", "−3.0% compared to previous period");
    expect(screen.getByText("−3.0%")).toHaveClass("text-destructive");
    unmount();

    render(<StatCard metric={{ ...metric, change: 0 }} />);
    expect(screen.getByText("0.0%")).toHaveClass("text-muted-foreground");
    expect(screen.getByText("0.0%").querySelector("svg")).toBeNull();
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

  // ARCHITECTURE.md section 4.3: the cards must match the Phase 1 metric definitions.
  it("use the Phase 1 metric labels", () => {
    for (const metric of stats) render(<StatCard metric={metric} />);

    expect(screen.getAllByRole("heading").map((h) => h.textContent)).toEqual([
      "Visitors",
      "Average daily visitors",
      "Pageviews",
      "Custom events",
    ]);
  });

  it("say that Visitors counts a returning person once per day", async () => {
    render(<StatCard metric={stats[0]} />);

    await userEvent.click(screen.getByRole("button", { name: "About Visitors" }));

    expect(await screen.findByText(/counts three times/)).toBeVisible();
  });

  it("link each card to its own glossary entry", () => {
    expect(stats.map((s) => s.glossary)).toEqual(["visitors", "average-daily-visitors", "pageviews", "custom-events"]);
  });

  it("keep average daily visitors consistent with visitors over 30 days", () => {
    const [visitors, average] = stats;
    expect(average.value).toBe(Math.round((visitors.value / 30) * 10) / 10);
    expect(visitors.trend).toHaveLength(30);
  });
});

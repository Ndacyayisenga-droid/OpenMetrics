import { render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { StatCard } from "@/components/dashboard/StatCard";
import type { StatMetric } from "@/lib/dashboard-data";

// The sparkline is decorative (aria-hidden) and jsdom cannot lay out charts.
vi.mock("@/components/dashboard/Sparkline", () => ({ Sparkline: () => null }));

const metric: StatMetric = {
  id: "pageviews",
  labelKey: "stats.pageviews",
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

    const change = screen.getByText("12.5%");
    expect(change).toHaveAttribute("title", "+12.5% compared to previous period");
  });
});

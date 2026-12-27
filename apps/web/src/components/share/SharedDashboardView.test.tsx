import { render, screen, within } from "@testing-library/react";
import { operationExamples, type Schemas } from "@openmetrics/api-client";
import { describe, expect, it } from "vitest";
import { SharedDashboardView } from "@/components/share/SharedDashboardView";
import { toSharedView } from "@/lib/shared-dashboard";

const EXAMPLE = Object.values(operationExamples.viewSharedDashboard.examples)[0] as Schemas["SharedDashboard"];

describe("SharedDashboardView", () => {
  it("shows every shared view and marks the current range", () => {
    // GIVEN
    render(<SharedDashboardView view={toSharedView(EXAMPLE)} range="7d" />);

    // THEN
    expect(screen.getByRole("heading", { level: 1, name: "example.com" })).toBeInTheDocument();
    const ranges = screen.getByRole("navigation", { name: "Date range" });
    expect(within(ranges).getByRole("link", { current: "page" })).toHaveAttribute("href", "?range=7d");
    expect(within(screen.getByRole("region", { name: "Totals" })).getByText("11,840")).toBeInTheDocument();
    expect(screen.getByText("/pricing")).toBeInTheDocument();
    expect(screen.getByText("google.com")).toBeInTheDocument();
    expect(screen.getByRole("rowheader", { name: "Signup" })).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: /settings|dashboard/i })).not.toBeInTheDocument();
  });

  it("shows only the views a link shares", () => {
    // GIVEN
    const pagesOnly: Schemas["SharedDashboard"] = {
      ...EXAMPLE,
      sections: ["pages"],
      aggregate: null,
      timeseries: null,
      conversions: null,
      breakdowns: EXAMPLE.breakdowns.filter((breakdown) => breakdown.dimension === "page"),
    };

    // WHEN
    render(<SharedDashboardView view={toSharedView(pagesOnly)} range="30d" />);

    // THEN
    expect(screen.getByText("/pricing")).toBeInTheDocument();
    expect(screen.queryByRole("region", { name: "Totals" })).not.toBeInTheDocument();
    expect(screen.queryByText("google.com")).not.toBeInTheDocument();
    expect(screen.queryByText("Signup")).not.toBeInTheDocument();
  });
});

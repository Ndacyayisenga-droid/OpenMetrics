import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { CountryCard } from "@/components/dashboard/CountryCard";
import { DevicesCard } from "@/components/dashboard/DevicesCard";
import { RecentEventsCard } from "@/components/dashboard/RecentEventsCard";
import { TopPagesCard } from "@/components/dashboard/TopPagesCard";
import { TrafficOverviewCard } from "@/components/dashboard/TrafficOverviewCard";

describe("dashboard cards without data", () => {
  it("traffic overview explains the empty chart and links to the install instructions", () => {
    render(<TrafficOverviewCard data={[]} />);

    expect(screen.getByText("No data for this period")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Install tracking script" })).toHaveAttribute("href", "/developers");
  });

  it("recent events says no events have arrived and links to the install instructions", () => {
    render(<RecentEventsCard events={[]} />);

    expect(screen.getByText("No events yet")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Install tracking script" })).toBeInTheDocument();
    expect(screen.queryByRole("listitem")).not.toBeInTheDocument();
  });

  it.each([
    ["top pages", <TopPagesCard key="pages" pages={[]} />],
    ["countries", <CountryCard key="countries" items={[]} />],
    ["devices", <DevicesCard key="devices" items={[]} />],
  ])("%s shows the no-data state instead of an empty list", (_, card) => {
    render(card);

    expect(screen.getByText("No data for this period")).toBeInTheDocument();
    expect(screen.queryByRole("listitem")).not.toBeInTheDocument();
  });
});

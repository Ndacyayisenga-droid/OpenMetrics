import { render, screen, within } from "@testing-library/react";
import { NuqsTestingAdapter } from "nuqs/adapters/testing";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import { LocationsTab } from "@/components/reports/LocationsTab";
import { emptyLocations } from "@/lib/data/stats";
import type { LocationData } from "@/lib/data/types";

const data: LocationData = {
  range: { from: "2026-12-01", to: "2026-12-07", timezone: "UTC" },
  breakdowns: {
    country: [
      { value: "DE", label: "Germany", visitors: 60, pageviews: 90, share: 60 },
      { value: null, visitors: 40, pageviews: 41, share: 40 },
    ],
    region: [{ value: "Bavaria, DE", label: "Bavaria, Germany", visitors: 60, pageviews: 90, share: 100 }],
    city: [
      { value: "Munich, Bavaria, DE", label: "Munich, Bavaria, Germany", visitors: 1250, pageviews: 2400, share: 75 },
      { value: null, visitors: 400, pageviews: 410, share: 25 },
    ],
  },
  notCollected: [],
};

describe("LocationsTab", () => {
  it("lists countries first, with unknown for no location, the DB-IP link and how precise locations are", () => {
    // GIVEN
    render(<LocationsTab data={data} />, { wrapper: NuqsTestingAdapter });

    // THEN
    expect(screen.getByRole("rowheader", { name: "Germany" })).toBeInTheDocument();
    expect(screen.getByRole("rowheader", { name: "Unknown" })).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "IP Geolocation by DB-IP" })).toHaveAttribute("href", "https://db-ip.com");
    expect(screen.getByText(/They are approximate/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "About Locations" })).toBeInTheDocument();
  });

  it("shows regions and cities on their own tabs", async () => {
    // GIVEN
    render(<LocationsTab data={data} />, { wrapper: NuqsTestingAdapter });

    // WHEN
    await userEvent.click(screen.getByRole("tab", { name: "Regions" }));

    // THEN
    expect(screen.getByRole("rowheader", { name: "Bavaria, Germany" })).toBeInTheDocument();

    // WHEN
    await userEvent.click(screen.getByRole("tab", { name: "Cities" }));

    // THEN
    const rows = screen.getAllByRole("row").slice(1);
    expect(rows.map((row) => within(row).getByRole("rowheader").textContent)).toEqual([
      "Munich, Bavaria, Germany",
      "Unknown",
    ]);
    expect(rows.map((row) => within(row).getAllByRole("cell").slice(1).map((cell) => cell.textContent))).toEqual([
      ["1,250 (75.0%)", "2,400"],
      ["400 (25.0%)", "410"],
    ]);
  });

  it("says why regions and cities can be missing", async () => {
    // GIVEN
    render(<LocationsTab data={emptyLocations} />, { wrapper: NuqsTestingAdapter });

    // THEN
    expect(screen.getByText("No data for this period")).toBeInTheDocument();

    // WHEN
    await userEvent.click(screen.getByRole("tab", { name: "Cities" }));

    // THEN
    expect(screen.getByText(/They need a city-level GeoIP database/)).toBeInTheDocument();
  });

  it.each([
    [["region", "city"] as const, ["Countries"], "This website stores the country only"],
    [["city"] as const, ["Countries", "Regions"], "This website stores no cities"],
  ])("leaves out the dimensions the website no longer collects and says why (%s)", (notCollected, tabs, reason) => {
    // WHEN
    render(<LocationsTab data={{ ...data, notCollected: [...notCollected] }} />, { wrapper: NuqsTestingAdapter });

    // THEN
    expect(screen.getAllByRole("tab").map((tab) => tab.textContent)).toEqual(tabs);
    expect(screen.getByText(new RegExp(reason))).toBeInTheDocument();
  });

  it("explains nothing about precision when every dimension is collected", () => {
    render(<LocationsTab data={data} />, { wrapper: NuqsTestingAdapter });
    expect(screen.getAllByRole("tab")).toHaveLength(3);
    expect(screen.queryByText(/This website stores/)).not.toBeInTheDocument();
  });
});

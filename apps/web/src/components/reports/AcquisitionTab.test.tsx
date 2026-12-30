import { render, screen, within } from "@testing-library/react";
import { NuqsTestingAdapter, type OnUrlUpdateFunction } from "nuqs/adapters/testing";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { AcquisitionTab } from "@/components/reports/AcquisitionTab";
import { emptyAcquisition } from "@/lib/data/stats";
import type { AcquisitionData } from "@/lib/data/types";

const data: AcquisitionData = {
  range: { from: "2026-12-01", to: "2026-12-07", timezone: "UTC" },
  count: "pageviews",
  breakdowns: {
    channel: [
      { value: "organic_search", visitors: 60, pageviews: 90, share: 60 },
      { value: "direct", visitors: 40, pageviews: 41, share: 40 },
    ],
    source: [
      { value: "google.com", visitors: 60, pageviews: 90, share: 60 },
      { value: null, visitors: 40, pageviews: 41, share: 40 },
    ],
    medium: [{ value: null, visitors: 100, pageviews: 131, share: 100 }],
    campaign: [
      { value: "december-launch", visitors: 1250, pageviews: 2400, share: 75 },
      { value: null, visitors: 400, pageviews: 410, share: 25 },
    ],
    term: [],
    content: [],
  },
};

describe("AcquisitionTab", () => {
  it("shows visitors by channel with the glossary's channel names", () => {
    // GIVEN
    render(<AcquisitionTab data={data} />, { wrapper: NuqsTestingAdapter });

    // THEN
    const channels = screen.getAllByRole("list")[0];
    expect(within(channels).getAllByRole("listitem").map((item) => item.textContent)).toEqual([
      "Organic search60.0%",
      "Direct40.0%",
    ]);
    expect(screen.getByRole("button", { name: "About Channels" })).toBeInTheDocument();
  });

  it("lists sources with direct for none, then each UTM parameter on its own tab", async () => {
    // GIVEN
    render(<AcquisitionTab data={data} />, { wrapper: NuqsTestingAdapter });

    // THEN
    expect(screen.getByRole("rowheader", { name: "google.com" })).toBeInTheDocument();
    expect(screen.getByRole("rowheader", { name: "Direct" })).toBeInTheDocument();

    // WHEN
    await userEvent.click(screen.getByRole("tab", { name: "Campaign" }));

    // THEN
    const rows = screen.getAllByRole("row").slice(1);
    expect(rows.map((row) => within(row).getAllByRole("cell").slice(1).map((cell) => cell.textContent))).toEqual([
      ["1,250 (75.0%)", "2,400"],
      ["400 (25.0%)", "410"],
    ]);
    expect(screen.getByRole("rowheader", { name: "None" })).toBeInTheDocument();
    expect(screen.getByRole("progressbar", { name: "december-launch" })).toBeInTheDocument();

    // WHEN
    await userEvent.click(screen.getByRole("tab", { name: "Term" }));

    // THEN
    expect(screen.getByText("No data for this period")).toBeInTheDocument();
  });

  it("says there is no data yet without any", () => {
    // GIVEN
    render(<AcquisitionTab data={emptyAcquisition} />, { wrapper: NuqsTestingAdapter });

    // THEN
    expect(screen.getAllByText("No data for this period")).toHaveLength(2);
  });

  it("counts visits by their first event's source on request, with their visitors", async () => {
    // GIVEN visits: their shares are of the visits
    const visits: AcquisitionData = {
      ...data,
      count: "visits",
      breakdowns: {
        ...data.breakdowns,
        source: [
          { value: "google.com", visitors: 50, pageviews: 120, visits: 75, share: 75 },
          { value: null, visitors: 20, pageviews: 30, visits: 25, share: 25 },
        ],
      },
    };
    const onUrlUpdate = vi.fn<OnUrlUpdateFunction>();
    render(
      <NuqsTestingAdapter onUrlUpdate={onUrlUpdate} searchParams="?count=visits">
        <AcquisitionTab data={visits} />
      </NuqsTestingAdapter>,
    );

    // THEN
    expect(screen.getByRole("button", { name: "Visits" })).toHaveAttribute("aria-pressed", "true");
    const rows = screen.getAllByRole("row").slice(1);
    expect(rows.map((row) => within(row).getAllByRole("cell").slice(1).map((cell) => cell.textContent))).toEqual([
      ["75 (75.0%)", "50"],
      ["25 (25.0%)", "20"],
    ]);
    expect(screen.getAllByRole("columnheader").map((header) => header.textContent)).toContain("Visits");

    // WHEN back to pageviews, the default, which leaves the parameter out
    await userEvent.click(screen.getByRole("button", { name: "Pageviews" }));

    // THEN
    expect(onUrlUpdate.mock.calls.at(-1)?.[0].searchParams.has("count")).toBe(false);
  });
});

import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { EventsTrendCard } from "@/components/events/EventsTrendCard";

const tableRows = () =>
  [...screen.getByRole("table").querySelectorAll("tr")].map((row) => [...row.children].map((cell) => cell.textContent));

const note = (date: string, text: string) => ({ id: `a-${date}-${text}`, date, text, editable: true });

describe("EventsTrendCard", () => {
  it("adds the comparison to the legend and the data table, with a dash where the comparison has no point", () => {
    render(
      <EventsTrendCard
        data={[
          { date: "2026-12-08", customEvents: 12, previousCustomEvents: 10 },
          { date: "2026-12-09", customEvents: 14 },
        ]}
      />,
    );

    expect(screen.getAllByRole("listitem").map((item) => item.textContent)).toEqual([
      "Custom Events",
      "Custom Events, compared",
    ]);
    expect(tableRows()).toEqual([
      ["Date", "Custom Events", "Custom Events, compared"],
      ["Dec 8", "12", "10"],
      ["Dec 9", "14", "–"],
    ]);
  });

  it("puts each annotation in the range on its day, an hourly chart's first hour of it", () => {
    render(
      <EventsTrendCard
        data={[
          { date: "2026-12-08T00:00", customEvents: 1 },
          { date: "2026-12-08T01:00", customEvents: 2 },
        ]}
        annotations={[note("2026-12-08", "Launch"), note("2026-12-08", "Ad campaign"), note("2026-11-01", "Out of range")]}
      />,
    );

    expect(screen.queryByRole("list")).not.toBeInTheDocument();
    expect(tableRows()).toEqual([
      ["Date", "Custom Events", "Annotations"],
      ["Dec 8, 00:00", "1", "Launch; Ad campaign"],
      ["Dec 8, 01:00", "2", ""],
    ]);
  });
});

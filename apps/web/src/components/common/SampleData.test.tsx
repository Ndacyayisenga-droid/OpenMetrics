import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { SampleDataBadge, SampleDataNotice } from "@/components/common/SampleData";
import { RecentEventsCard } from "@/components/dashboard/RecentEventsCard";

describe("sample data markers", () => {
  it("says at the top of a page that its figures are examples", () => {
    // WHEN
    render(<SampleDataNotice />);

    // THEN
    expect(screen.getByRole("note")).toHaveTextContent(
      "Preview with sample data. The figures on this page are examples, not data from your websites.",
    );
  });

  it("labels a card as sample data", () => {
    // WHEN
    render(<SampleDataBadge />);

    // THEN
    expect(screen.getByText("Sample data")).toBeInTheDocument();
  });

  it("labels the dashboard's recent events only while they are samples", () => {
    // GIVEN
    const events = [{ id: "e1", name: "signup", kind: "conversion", minutesAgo: 2 }] as const;

    // WHEN
    const { rerender } = render(<RecentEventsCard events={events} sample />);

    // THEN
    expect(screen.getByText("Sample data")).toBeInTheDocument();
    rerender(<RecentEventsCard events={events} />);
    expect(screen.queryByText("Sample data")).not.toBeInTheDocument();
  });
});

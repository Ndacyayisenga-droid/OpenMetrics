import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { EventBreakdown } from "@/components/events/EventBreakdown";

describe("Events page without data", () => {
  it("the event names show the no-data state", () => {
    render(<EventBreakdown names={[]} />);

    expect(screen.getByText("No data for this period")).toBeInTheDocument();
    expect(screen.queryByRole("table")).not.toBeInTheDocument();
  });
});

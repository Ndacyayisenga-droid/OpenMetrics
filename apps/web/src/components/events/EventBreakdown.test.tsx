import { render, screen, within } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { EventBreakdown } from "@/components/events/EventBreakdown";

const names = [
  { name: "signup", customEvents: 8773, visitors: 8071, share: 75 },
  { name: "download", customEvents: 2924, visitors: 2400, share: 25 },
];

describe("EventBreakdown", () => {
  it("lists each event name with its custom events, share and visitors", () => {
    render(<EventBreakdown names={names} />);

    const row = screen.getByRole("row", { name: /signup/ });
    expect(within(row).getByRole("rowheader")).toHaveTextContent("signup");
    expect(within(row).getAllByRole("cell").map((c) => c.textContent)).toEqual(["8,773 (75.0%)", "8,071"]);
    expect(screen.getAllByRole("row")).toHaveLength(3);
    expect(screen.queryByText(/Showing the top/)).not.toBeInTheDocument();
  });

  it("says when the API has more names than it shows", () => {
    render(<EventBreakdown names={names} more />);

    expect(screen.getByText("Showing the top 2 event names.")).toBeInTheDocument();
  });
});

import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { GoalsView } from "@/components/goals/GoalsView";

// The chart is covered by its own tests; jsdom cannot lay it out.
vi.mock("@/components/common/TrendChart", () => ({
  TrendChart: () => null,
  TrendLegend: () => null,
}));

describe("GoalsView without goals", () => {
  it("shows an empty state with its own button to create a goal", () => {
    render(<GoalsView initial={[]} />);

    expect(screen.getByText("No goals yet")).toBeInTheDocument();
    // One "New Goal" button in the header and one in the empty state.
    expect(screen.getAllByRole("button", { name: /new goal/i })).toHaveLength(2);
  });

  it("replaces the empty state with the list once a goal is created", async () => {
    const user = userEvent.setup();
    render(<GoalsView initial={[]} />);

    const emptyState = screen.getByText("No goals yet").closest('[data-slot="empty-state"]') as HTMLElement;
    await user.click(within(emptyState).getByRole("button", { name: /new goal/i }));
    const dialog = await screen.findByRole("dialog");
    await user.type(within(dialog).getByRole("textbox"), "Newsletter sign-up");
    await user.click(within(dialog).getByRole("button", { name: /new goal/i }));

    expect(await screen.findByText("Newsletter sign-up")).toBeInTheDocument();
    expect(screen.queryByText("No goals yet")).not.toBeInTheDocument();
  });
});

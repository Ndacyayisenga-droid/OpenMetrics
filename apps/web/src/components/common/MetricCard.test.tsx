import { render, screen } from "@testing-library/react";
import { Users } from "lucide-react";
import { describe, expect, it } from "vitest";
import { ChangeBadge, MetricCard } from "@/components/common/MetricCard";

describe("MetricCard", () => {
  it("shows the label and value", () => {
    render(<MetricCard icon={Users} iconClassName="" label="Total events" value="1,234" />);

    expect(screen.getByText("Total events")).toBeInTheDocument();
    expect(screen.getByText("1,234")).toBeInTheDocument();
  });

  it("shows the footer only when one is given", () => {
    const { rerender } = render(
      <MetricCard icon={Users} iconClassName="" label="Goals" value="3" footer="Last 30 days" />,
    );
    expect(screen.getByText("Last 30 days")).toBeInTheDocument();

    rerender(<MetricCard icon={Users} iconClassName="" label="Goals" value="3" />);
    expect(screen.queryByText("Last 30 days")).not.toBeInTheDocument();
  });

  it("hides the decorative icon from assistive technology", () => {
    const { container } = render(
      <MetricCard icon={Users} iconClassName="" label="Goals" value="3" />,
    );

    expect(container.querySelector("svg")).toHaveAttribute("aria-hidden", "true");
  });
});

describe("ChangeBadge", () => {
  it("shows the change with one decimal place", () => {
    render(<ChangeBadge value={7} />);

    expect(screen.getByText("↑ 7.0%")).toHaveClass("text-success");
  });

  it("shows a drop with a down arrow and no change without one", () => {
    const { rerender } = render(<ChangeBadge value={-3} />);
    expect(screen.getByText("↓ 3.0%")).toHaveClass("text-destructive");

    rerender(<ChangeBadge value={0} />);
    expect(screen.getByText("0.0%")).toHaveClass("text-muted-foreground");
  });
});

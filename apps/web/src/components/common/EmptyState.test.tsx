import { render, screen } from "@testing-library/react";
import { Inbox } from "lucide-react";
import { describe, expect, it } from "vitest";
import { DonutChart } from "@/components/common/DonutChart";
import { EmptyState, InstallTrackingLink } from "@/components/common/EmptyState";
import { TrendChart } from "@/components/common/TrendChart";

describe("EmptyState", () => {
  it("shows the title, description and action", () => {
    render(
      <EmptyState icon={Inbox} title="Nothing here" description="Add something first." action={<button>Add</button>} />,
    );

    expect(screen.getByText("Nothing here")).toBeInTheDocument();
    expect(screen.getByText("Add something first.")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Add" })).toBeInTheDocument();
  });

  it("works with only an icon and a title", () => {
    const { container } = render(<EmptyState icon={Inbox} title="Nothing here" />);

    expect(screen.getByText("Nothing here")).toBeInTheDocument();
    expect(container.querySelector("svg")).toHaveAttribute("aria-hidden", "true");
  });
});

describe("InstallTrackingLink", () => {
  it("links to the tracking script instructions", () => {
    render(<InstallTrackingLink />);

    expect(screen.getByRole("link", { name: "Install tracking script" })).toHaveAttribute("href", "/developers");
  });
});

describe("shared charts without data", () => {
  it("TrendChart shows an empty state instead of an empty chart", () => {
    render(<TrendChart label="Trend" data={[]} series={[]} yTicks={[0]} yFormat={String} />);

    expect(screen.getByText("No data for this period")).toBeInTheDocument();
  });

  it("DonutChart shows an empty state when there are no slices", () => {
    render(<DonutChart slices={[]} />);

    expect(screen.getByText("No data for this period")).toBeInTheDocument();
  });

  it("DonutChart shows an empty state when every slice is zero", () => {
    render(<DonutChart slices={[{ key: "direct", label: "Direct", share: 0, color: "red" }]} />);

    expect(screen.getByText("No data for this period")).toBeInTheDocument();
  });
});

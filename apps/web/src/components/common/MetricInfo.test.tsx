import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import { MetricInfo } from "@/components/common/MetricInfo";

describe("MetricInfo", () => {
  it("gives each metric's definition with its term linking to the glossary entry, then the note", async () => {
    // GIVEN
    render(<MetricInfo ids={["visitors", "pageviews"]} label="Traffic Overview" note="Per day." />);

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "About Traffic Overview" }));

    // THEN
    const visitors = await screen.findByRole("link", { name: "Visitors" });
    expect(visitors).toHaveAttribute("href", "/glossary#visitors");
    expect(visitors.parentElement).toHaveTextContent(/^Visitors: Sum of daily unique visitors/);
    expect(screen.getByRole("link", { name: "Pageviews" })).toHaveAttribute("href", "/glossary#pageviews");
    expect(screen.getByText("Per day.")).toBeVisible();
  });
});

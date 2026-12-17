import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { SampleDataBadge, SampleDataNotice } from "@/components/common/SampleData";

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

});

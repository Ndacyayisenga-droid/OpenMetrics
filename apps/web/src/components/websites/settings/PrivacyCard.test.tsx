import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { PrivacyCard } from "./PrivacyCard";

function retention(): string | null | undefined {
  return screen.getByText("Data retention").nextElementSibling?.textContent;
}

describe("PrivacyCard", () => {
  it("shows the site's retention period", () => {
    render(<PrivacyCard retentionMonths={3} />);

    expect(retention()).toBe("3 months");
  });

  it("says one month in the singular", () => {
    render(<PrivacyCard retentionMonths={1} />);

    expect(retention()).toBe("1 month");
  });

  it("shows the default of 24 months without a site", () => {
    render(<PrivacyCard />);

    expect(retention()).toBe("24 months");
    expect(screen.getByText("IP addresses")).toBeInTheDocument();
    // The location precision is a setting of each site, with a card of its own (LocationPrecisionCard).
    expect(screen.queryByText("Location precision")).not.toBeInTheDocument();
  });
});

import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { EXCLUDE_BROWSER, INCLUDE_BROWSER, OwnVisitsCard } from "@/components/websites/settings/OwnVisitsCard";

describe("OwnVisitsCard", () => {
  it("shows the console line for the website, with a copy button, and the line that undoes it", () => {
    // WHEN
    render(<OwnVisitsCard hostnames={["shop.example.com", "www.shop.example.com"]} />);

    // THEN
    expect(screen.getByText(/open shop\.example\.com in each browser you use/)).toBeInTheDocument();
    expect(screen.getByText(EXCLUDE_BROWSER)).toBeInTheDocument();
    expect(screen.getByText(INCLUDE_BROWSER)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Copy" })).toBeInTheDocument();
  });

  it("uses the tracker's key", () => {
    expect(EXCLUDE_BROWSER).toBe('localStorage.setItem("openmetrics_ignore", "1")');
    expect(INCLUDE_BROWSER).toBe('localStorage.removeItem("openmetrics_ignore")');
  });
});

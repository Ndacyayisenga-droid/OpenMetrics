import { render, screen } from "@testing-library/react";
import { NuqsTestingAdapter } from "nuqs/adapters/testing";
import { describe, expect, it } from "vitest";
import { CountryCard } from "@/components/dashboard/CountryCard";

describe("CountryCard", () => {
  it("credits DB-IP, whose licence requires a link wherever its country data is shown", () => {
    render(<CountryCard items={[{ code: "DE", name: "Germany", isoNumeric: "276", share: 42 }]} />, { wrapper: NuqsTestingAdapter });

    const link = screen.getByRole("link", { name: "IP Geolocation by DB-IP" });
    expect(link).toHaveAttribute("href", "https://db-ip.com");
    expect(link).toHaveAttribute("rel", "noopener noreferrer");
  });

  it("shows no credit while there is no country data", () => {
    render(<CountryCard items={[]} />, { wrapper: NuqsTestingAdapter });

    expect(screen.queryByRole("link", { name: "IP Geolocation by DB-IP" })).not.toBeInTheDocument();
  });
});

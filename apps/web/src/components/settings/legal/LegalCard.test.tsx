import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { LegalCard } from "@/components/settings/legal/LegalCard";
import type { Legal } from "@/lib/data/types";

const links: Legal["links"] = {
  terms: "https://www.example.com/terms",
  privacy: "https://www.example.com/privacy",
  dpa: "https://www.example.com/dpa",
  subprocessors: "https://www.example.com/subprocessors",
};

describe("LegalCard", () => {
  it("links to the legal pages and says which terms the user accepted", () => {
    render(<LegalCard legal={{ terms: { version: "2027-01-15", acceptedAt: "2027-01-20T08:30:00Z" }, links }} />);

    expect(screen.getByText(/You accepted version 2027-01-15/)).toBeInTheDocument();
    expect(screen.getAllByRole("link").map((link) => link.getAttribute("href"))).toEqual([
      links.terms,
      links.privacy,
      links.dpa,
      links.subprocessors,
    ]);
    expect(screen.getByRole("link", { name: /^Sub-processors/ })).toHaveAttribute("target", "_blank");
  });

  it("shows only the links when the service requires no terms", () => {
    render(<LegalCard legal={{ terms: null, links }} />);

    expect(screen.queryByText(/You accepted/)).not.toBeInTheDocument();
    expect(screen.getAllByRole("link")).toHaveLength(4);
  });
});

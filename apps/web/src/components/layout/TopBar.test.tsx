import { render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { TopBar } from "@/components/layout/TopBar";

vi.mock("next/navigation", () => ({ usePathname: () => "/" }));
vi.mock("@/components/layout/MobileNav", () => ({ MobileNav: () => null }));
vi.mock("@/components/common/SitesProvider", () => ({
  useSites: () => ({ sites: [{ domain: "example.com" }], selected: "example.com", select: vi.fn() }),
}));

describe("TopBar", () => {
  // WCAG 2.5.3: the accessible name must contain the visible text.
  it("names the site picker with the visible site name", () => {
    render(<TopBar user={{ initial: "N" }} />);

    expect(screen.getByRole("button", { name: /^Select website:\s*example\.com$/ })).toBeInTheDocument();
  });

  // Below the sm breakpoint only the calendar icon is visible.
  it("gives the date range button a name even when its text is visually hidden", () => {
    render(<TopBar user={{ initial: "N" }} />);

    expect(screen.getByRole("button", { name: "Last 30 days" })).toBeInTheDocument();
  });
});

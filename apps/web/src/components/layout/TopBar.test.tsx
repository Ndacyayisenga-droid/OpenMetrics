import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { TopBar } from "@/components/layout/TopBar";

vi.mock("next/navigation", () => ({ usePathname: () => "/" }));
vi.mock("@/components/layout/MobileNav", () => ({ MobileNav: () => null }));
vi.mock("@/components/common/SitesProvider", () => ({
  useSites: () => ({ sites: [{ domain: "example.com" }], selected: "example.com", select: vi.fn() }),
}));

const logout = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth/actions", () => ({ logout }));

const user = { fullName: "Ada Lovelace", email: "ada@example.com", initial: "A" };

describe("TopBar", () => {
  // WCAG 2.5.3: the accessible name must contain the visible text.
  it("names the site picker with the visible site name", () => {
    render(<TopBar user={user} />);

    expect(screen.getByRole("button", { name: /^Select website:\s*example\.com$/ })).toBeInTheDocument();
  });

  // Below the sm breakpoint only the calendar icon is visible.
  it("gives the date range button a name even when its text is visually hidden", () => {
    render(<TopBar user={user} />);

    expect(screen.getByRole("button", { name: "Last 30 days" })).toBeInTheDocument();
  });

  it("shows the signed-in user and signs out from the account menu", async () => {
    // GIVEN
    render(<TopBar user={user} />);

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Account menu for Ada Lovelace" }));

    // THEN
    expect(await screen.findByText("ada@example.com")).toBeInTheDocument();
    await userEvent.click(await screen.findByRole("menuitem", { name: "Sign out" }));
    expect(logout).toHaveBeenCalledTimes(1);
  });
});

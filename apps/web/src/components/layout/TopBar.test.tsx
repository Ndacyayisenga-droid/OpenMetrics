import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { NuqsTestingAdapter, type OnUrlUpdateFunction } from "nuqs/adapters/testing";
import { describe, expect, it, vi } from "vitest";
import { TopBar } from "@/components/layout/TopBar";

vi.mock("next/navigation", () => ({ usePathname: () => "/" }));
vi.mock("@/components/layout/MobileNav", () => ({ MobileNav: () => null }));

const logout = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth/actions", () => ({ logout }));

const user = { fullName: "Ada Lovelace", email: "ada@example.com", initial: "A" };
const sites = [
  { id: "site-1", label: "example.com" },
  { id: "site-2", label: "blog.example.com" },
];

function renderTopBar({ site, onUrlUpdate }: { site?: string; onUrlUpdate?: OnUrlUpdateFunction } = {}) {
  return render(
    <NuqsTestingAdapter searchParams={site ? { site } : {}} onUrlUpdate={onUrlUpdate}>
      <TopBar user={user} sites={sites} />
    </NuqsTestingAdapter>,
  );
}

describe("TopBar", () => {
  // WCAG 2.5.3: the accessible name must contain the visible text.
  it("names the site picker with the visible site name", () => {
    renderTopBar();

    expect(screen.getByRole("button", { name: /^Select website:\s*example\.com$/ })).toBeInTheDocument();
  });

  it("shows the site of the URL and puts the chosen site into the URL", async () => {
    // GIVEN
    const onUrlUpdate = vi.fn<OnUrlUpdateFunction>();
    renderTopBar({ site: "site-2", onUrlUpdate });
    expect(screen.getByRole("button", { name: /^Select website:\s*blog\.example\.com$/ })).toBeInTheDocument();

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: /^Select website/ }));
    await userEvent.click(await screen.findByRole("menuitemradio", { name: "example.com" }));

    // THEN
    await vi.waitFor(() => expect(onUrlUpdate).toHaveBeenCalled());
    expect(onUrlUpdate.mock.calls.at(-1)?.[0].searchParams.get("site")).toBe("site-1");
    await vi.waitFor(() => expect(screen.queryByRole("menu")).not.toBeInTheDocument());
  });

  it("shows the first site for a site the organization does not have", () => {
    renderTopBar({ site: "unknown" });

    expect(screen.getByRole("button", { name: /^Select website:\s*example\.com$/ })).toBeInTheDocument();
  });

  // Below the sm breakpoint only the calendar icon is visible.
  it("gives the date range button a name even when its text is visually hidden", () => {
    renderTopBar();

    expect(screen.getByRole("button", { name: "Last 30 days" })).toBeInTheDocument();
  });

  it("shows the signed-in user and signs out from the account menu", async () => {
    // GIVEN
    renderTopBar();

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Account menu for Ada Lovelace" }));

    // THEN
    expect(await screen.findByText("ada@example.com")).toBeInTheDocument();
    await userEvent.click(await screen.findByRole("menuitem", { name: "Sign out" }));
    expect(logout).toHaveBeenCalledTimes(1);
  });
});

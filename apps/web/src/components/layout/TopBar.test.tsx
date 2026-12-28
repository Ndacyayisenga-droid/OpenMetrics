import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { NuqsTestingAdapter, type OnUrlUpdateFunction } from "nuqs/adapters/testing";
import { describe, expect, it, vi } from "vitest";
import { TopBar } from "@/components/layout/TopBar";

// Updates that reload the page's data run in the page transition, which keeps the current page on screen meanwhile.
const pageTransition = vi.hoisted(() => vi.fn((update: () => unknown) => void update()));
vi.mock("@/components/layout/PageTransition", () => ({ usePageTransition: () => pageTransition }));

const navigation = vi.hoisted(() => ({ pathname: "/", push: vi.fn() }));
vi.mock("next/navigation", () => ({ usePathname: () => navigation.pathname, useRouter: () => ({ push: navigation.push }) }));
vi.mock("@/components/layout/MobileNav", () => ({ MobileNav: () => null }));

const logout = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth/actions", () => ({ logout }));

const user = { fullName: "Ada Lovelace", email: "ada@example.com", initial: "A" };
const sites = [
  { id: "site-1", label: "example.com", environments: ["production"] },
  { id: "site-2", label: "blog.example.com", environments: ["production", "staging"] },
];

function renderTopBar({
  site,
  environment,
  onUrlUpdate,
}: { site?: string; environment?: string; onUrlUpdate?: OnUrlUpdateFunction } = {}) {
  return render(
    <NuqsTestingAdapter
      searchParams={{ ...(site ? { site } : {}), ...(environment ? { environment } : {}) }}
      onUrlUpdate={onUrlUpdate}
    >
      <TopBar user={user} sites={sites} />
    </NuqsTestingAdapter>,
  );
}

vi.mock("@/lib/data/organization-actions", () => ({ selectOrganization: vi.fn(), createOrganization: vi.fn() }));

describe("TopBar", () => {
  it("shows the organization switcher with the organization shown", () => {
    render(
      <NuqsTestingAdapter>
        <TopBar
          user={user}
          sites={sites}
          organizations={[
            { id: "org-1", name: "Example Ltd", role: "owner", require_mfa: false, created_at: "2026-12-13T09:00:00Z" },
            { id: "org-2", name: "Riverside Bakery", role: "viewer", require_mfa: false, created_at: "2026-12-20T09:00:00Z" },
          ]}
          organizationId="org-2"
        />
      </NuqsTestingAdapter>,
    );
    expect(screen.getByRole("button", { name: /^Organization:\s*Riverside Bakery$/ })).toBeInTheDocument();
  });

  it("shows no switcher without organizations", () => {
    renderTopBar();
    expect(screen.queryByRole("button", { name: /^Organization:/ })).toBeNull();
  });

  // WCAG 2.5.3: the accessible name must contain the visible text.
  it("names the site picker with the visible site name", () => {
    renderTopBar();

    expect(screen.getByRole("button", { name: /^Select website:\s*example\.com$/ })).toBeInTheDocument();
  });

  it("shows the site of the URL and puts the chosen site into the URL", async () => {
    // GIVEN
    const onUrlUpdate = vi.fn<OnUrlUpdateFunction>();
    renderTopBar({ site: "site-2", onUrlUpdate });
    pageTransition.mockClear();
    expect(screen.getByRole("button", { name: /^Select website:\s*blog\.example\.com$/ })).toBeInTheDocument();

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: /^Select website/ }));
    await userEvent.click(await screen.findByRole("menuitemradio", { name: "example.com" }));

    // THEN
    await vi.waitFor(() => expect(onUrlUpdate).toHaveBeenCalled());
    expect(onUrlUpdate.mock.calls.at(-1)?.[0].searchParams.get("site")).toBe("site-1");
    expect(pageTransition).toHaveBeenCalled();
    await vi.waitFor(() => expect(screen.queryByRole("menu")).not.toBeInTheDocument());
  });

  it("on a website's settings page, shows that site and opens the settings of the one chosen", async () => {
    // GIVEN
    navigation.pathname = "/websites/site-2/settings";
    renderTopBar();
    expect(screen.getByRole("button", { name: /^Select website:\s*blog\.example\.com$/ })).toBeInTheDocument();

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: /^Select website/ }));
    await userEvent.click(await screen.findByRole("menuitemradio", { name: "example.com" }));

    // THEN
    expect(navigation.push).toHaveBeenCalledWith("/websites/site-1/settings?site=site-1");
    navigation.pathname = "/";
  });

  it("shows the first site for a site the organization does not have", () => {
    renderTopBar({ site: "unknown" });

    expect(screen.getByRole("button", { name: /^Select website:\s*example\.com$/ })).toBeInTheDocument();
  });

  it("shows no environment picker for a site with production only", () => {
    renderTopBar({ site: "site-1" });

    expect(screen.queryByRole("button", { name: /^Environment/ })).not.toBeInTheDocument();
  });

  it("shows the environment of the URL and puts the chosen one into the URL", async () => {
    // GIVEN
    const onUrlUpdate = vi.fn<OnUrlUpdateFunction>();
    renderTopBar({ site: "site-2", onUrlUpdate });
    pageTransition.mockClear();
    expect(screen.getByRole("button", { name: /^Environment:\s*production$/ })).toBeInTheDocument();

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: /^Environment/ }));
    await userEvent.click(await screen.findByRole("menuitemradio", { name: "staging" }));

    // THEN
    await vi.waitFor(() => expect(onUrlUpdate).toHaveBeenCalled());
    expect(onUrlUpdate.mock.calls.at(-1)?.[0].searchParams.get("environment")).toBe("staging");
    expect(pageTransition).toHaveBeenCalled();
  });

  it("leaves production out of the URL", async () => {
    // GIVEN
    const onUrlUpdate = vi.fn<OnUrlUpdateFunction>();
    renderTopBar({ site: "site-2", environment: "staging", onUrlUpdate });
    expect(screen.getByRole("button", { name: /^Environment:\s*staging$/ })).toBeInTheDocument();

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: /^Environment/ }));
    await userEvent.click(await screen.findByRole("menuitemradio", { name: "production" }));

    // THEN
    await vi.waitFor(() => expect(onUrlUpdate).toHaveBeenCalled());
    expect(onUrlUpdate.mock.calls.at(-1)?.[0].searchParams.has("environment")).toBe(false);
  });

  it("shows production for an environment the site does not have", () => {
    renderTopBar({ site: "site-2", environment: "preview" });

    expect(screen.getByRole("button", { name: /^Environment:\s*production$/ })).toBeInTheDocument();
  });

  // Below the sm breakpoint only the calendar icon is visible.
  it("gives the date range button a name even when its text is visually hidden", () => {
    renderTopBar();

    expect(screen.getByRole("button", { name: /^Date range:\s*Last 30 days$/ })).toBeInTheDocument();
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

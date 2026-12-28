import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { MfaRequired } from "@/components/mfa/MfaRequired";
import { organizationsToOffer } from "@/lib/mfa";

const selectOrganization = vi.hoisted(() => vi.fn());
vi.mock("@/lib/data/organization-actions", () => ({ selectOrganization }));
const logout = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth/actions", () => ({ logout }));
const router = vi.hoisted(() => ({ push: vi.fn(), refresh: vi.fn() }));
vi.mock("next/navigation", () => ({ useRouter: () => router }));

const ACCOUNT = "https://idp.example/ui/console/users/me";

describe("the two-factor authentication page", () => {
  beforeEach(() => {
    selectOrganization.mockReset().mockResolvedValue({ ok: true, value: undefined });
    router.push.mockReset();
    router.refresh.mockReset();
  });

  it("names the organization and links to the account page", () => {
    render(<MfaRequired organizationName="Example Ltd" accountManagementUrl={ACCOUNT} others={[]} />);

    expect(screen.getByRole("heading", { name: "Two-factor authentication required" })).toBeInTheDocument();
    expect(screen.getByText(/^Example Ltd requires two-factor authentication/)).toBeInTheDocument();
    const setUp = screen.getByRole("link", { name: /Set up two-factor authentication/ });
    expect(setUp).toHaveAttribute("href", ACCOUNT);
    expect(setUp).toHaveAttribute("rel", "noopener noreferrer");
    expect(screen.queryByText(/another of your organizations/)).not.toBeInTheDocument();
  });

  it("continues to the dashboard, which checks again", async () => {
    const user = userEvent.setup();
    render(<MfaRequired accountManagementUrl={ACCOUNT} others={[]} />);

    expect(screen.getByText(/^This organization requires/)).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Continue" }));

    expect(router.push).toHaveBeenCalledWith("/");
  });

  it("opens another organization", async () => {
    // GIVEN
    const user = userEvent.setup();
    render(<MfaRequired organizationName="Example Ltd" accountManagementUrl={ACCOUNT} others={[{ id: "org-2", name: "Riverside Bakery" }]} />);

    // WHEN
    await user.click(screen.getByRole("button", { name: "Riverside Bakery" }));

    // THEN
    await waitFor(() => expect(router.push).toHaveBeenCalledWith("/"));
    expect(selectOrganization).toHaveBeenCalledWith("org-2");
  });

  it("explains when the other organization cannot be opened", async () => {
    const user = userEvent.setup();
    selectOrganization.mockResolvedValue({ ok: false, error: "organizations.switchFailed", keepKey: true });
    render(<MfaRequired accountManagementUrl={ACCOUNT} others={[{ id: "org-2", name: "Riverside Bakery" }]} />);

    await user.click(screen.getByRole("button", { name: "Riverside Bakery" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("The organization couldn't be switched. Try again.");
    expect(router.push).not.toHaveBeenCalled();
  });

  it("offers to sign out", () => {
    render(<MfaRequired accountManagementUrl={ACCOUNT} others={[]} />);

    expect(screen.getByRole("button", { name: "Sign out" })).toHaveAttribute("type", "submit");
  });
});

describe("organizationsToOffer", () => {
  it("offers only organizations that do not require two-factor authentication", () => {
    const organization = (id: string, requireMfa: boolean) => ({
      id,
      name: `Org ${id}`,
      role: "owner" as const,
      require_mfa: requireMfa,
      created_at: "2026-12-13T09:00:00Z",
    });

    expect(organizationsToOffer([organization("1", true), organization("2", false), organization("3", true)])).toEqual([
      { id: "2", name: "Org 2" },
    ]);
  });
});

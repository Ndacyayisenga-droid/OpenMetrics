import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { Schemas } from "@openmetrics/api-client";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { SupportAccessSettings } from "@/components/settings/support/SupportAccessSettings";
import type { SupportAccess } from "@/lib/data/support-access";

const actions = vi.hoisted(() => ({ grantSupportAccess: vi.fn(), revokeSupportAccess: vi.fn() }));
vi.mock("@/lib/data/support-access-actions", () => actions);

const ORG = "0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80";
const SHOP = "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01";

const grant = (overrides: Partial<Schemas["SupportGrant"]> = {}): Schemas["SupportGrant"] => ({
  id: "0193cc20-5a6b-7c8d-9e0f-1a2b3c4d5e6f",
  site_id: SHOP,
  note: "Ticket 4711",
  granted_by: "0193b8e0-0a1b-7c2d-8e3f-4a5b6c7d8e9f",
  created_at: "2026-12-28T09:00:00Z",
  expires_at: "2026-12-30T09:00:00Z",
  revoked_at: null,
  in_force: true,
  views: 2,
  last_viewed_at: "2026-12-28T10:12:00Z",
  ...overrides,
});

const support = (overrides: Partial<SupportAccess> = {}): SupportAccess => ({
  organizationId: ORG,
  canGrant: true,
  grants: [grant()],
  suspensions: [],
  sites: [{ id: SHOP, name: "Shop" }],
  ...overrides,
});

describe("SupportAccessSettings", () => {
  beforeEach(() => {
    actions.grantSupportAccess.mockReset();
    actions.revokeSupportAccess.mockReset();
  });

  it("lists the grants with their site, state and how often support looked", () => {
    render(<SupportAccessSettings support={support()} />);

    const list = screen.getByRole("list", { name: "Support access grants" });
    expect(within(list).getByText("Shop")).toBeInTheDocument();
    expect(within(list).getByText("Active")).toBeInTheDocument();
    expect(within(list).getByText(/Until Dec 30, 09:00:00 UTC · Ticket 4711/)).toBeInTheDocument();
    expect(within(list).getByText("Support looked 2 times, last at Dec 28, 10:12:00 UTC.")).toBeInTheDocument();
  });

  it("links to how support works", () => {
    render(<SupportAccessSettings support={support({ canGrant: false })} />);

    expect(screen.getByRole("link", { name: /^How support works/ })).toHaveAttribute("href", "https://docs.open-metrics.com/support/#access");
  });

  it("lets an owner grant access to a site for a chosen time", async () => {
    // GIVEN
    const user = userEvent.setup();
    const created = grant({ id: "0193cc21-5a6b-7c8d-9e0f-1a2b3c4d5e6f", site_id: null, note: null, views: 0, last_viewed_at: null });
    actions.grantSupportAccess.mockResolvedValue({ ok: true, value: created });
    render(<SupportAccessSettings support={support({ grants: [] })} />);
    expect(screen.getByText("Support has had no access in the last 90 days.")).toBeInTheDocument();

    // WHEN
    await user.selectOptions(screen.getByLabelText("Website"), "Shop");
    await user.selectOptions(screen.getByLabelText("For"), "7 days");
    await user.type(screen.getByLabelText("Note for support (optional)"), "Ticket 4711");
    await user.click(screen.getByRole("button", { name: "Grant access" }));

    // THEN
    expect(actions.grantSupportAccess).toHaveBeenCalledWith(ORG, { siteId: SHOP, hours: 168, note: "Ticket 4711" }, expect.any(String));
    const list = await screen.findByRole("list", { name: "Support access grants" });
    expect(within(list).getByText("All websites")).toBeInTheDocument();
    expect(within(list).getByText("Support hasn't looked yet.")).toBeInTheDocument();
  });

  it("lets an owner revoke a grant in force", async () => {
    // GIVEN
    const user = userEvent.setup();
    actions.revokeSupportAccess.mockResolvedValue({ ok: true, value: grant({ in_force: false, revoked_at: "2026-12-28T11:00:00Z" }) });
    render(<SupportAccessSettings support={support()} />);

    // WHEN
    await user.click(screen.getByRole("button", { name: "Revoke" }));

    // THEN
    await waitFor(() => expect(screen.getByText("Revoked")).toBeInTheDocument());
    expect(actions.revokeSupportAccess).toHaveBeenCalledWith(ORG, grant().id, expect.any(String));
    expect(screen.getByText(/Ended Dec 28, 11:00:00 UTC/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Revoke" })).not.toBeInTheDocument();
  });

  it("shows admins the grants without the form or revoke buttons", () => {
    render(<SupportAccessSettings support={support({ canGrant: false })} />);

    expect(screen.getByText("Only owners can grant or revoke support access.")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Grant access" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Revoke" })).not.toBeInTheDocument();
  });

  it("shows editors and viewers only suspensions in force, with the notice", () => {
    render(
      <SupportAccessSettings
        support={support({
          canGrant: false,
          grants: null,
          suspensions: [
            { id: "s1", site_id: SHOP, notice: "Your site sends spam. Reply to support.", created_at: "2026-12-28T12:00:00Z", lifted_at: null, in_force: true },
            { id: "s2", site_id: null, notice: "Old", created_at: "2026-12-01T12:00:00Z", lifted_at: "2026-12-02T12:00:00Z", in_force: false },
          ],
        })}
      />,
    );

    expect(screen.queryByText("Support access")).not.toBeInTheDocument();
    const alert = screen.getByRole("alert");
    expect(alert).toHaveTextContent("Shop: suspended since Dec 28, 12:00:00 UTC");
    expect(alert).toHaveTextContent("Your site sends spam. Reply to support.");
    expect(screen.queryByText("Old")).not.toBeInTheDocument();
  });

  it("explains a failed grant", async () => {
    const user = userEvent.setup();
    actions.grantSupportAccess.mockResolvedValue({ ok: false, error: "support.grantFailed", keepKey: false });
    render(<SupportAccessSettings support={support({ grants: [] })} />);

    await user.click(screen.getByRole("button", { name: "Grant access" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("Support access couldn't be granted. Try again.");
  });
});

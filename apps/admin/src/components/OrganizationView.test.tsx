import { render, screen } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { describeOverride, OrganizationView } from "@/components/OrganizationView";
import type { OrganizationDetail, PlanOverride } from "@/lib/types";

vi.mock("@/lib/actions", () => ({
  createOverride: vi.fn(),
  revokeOverride: vi.fn(),
  createAbuseFlag: vi.fn(),
  resolveAbuseFlag: vi.fn(),
  createSuspension: vi.fn(),
  liftSuspension: vi.fn(),
  cancelAccountDeletion: vi.fn(),
}));

const override: PlanOverride = {
  id: "01937a10-2c3d-7e4f-9a0b-1c2d3e4f5a60",
  plan_id: null,
  feature: "events",
  quantity: 2_000_000,
  starts_on: "2026-12-28",
  ends_on: "2027-01-28",
  reason: "Launch week",
  created_by: "grace@staff.test",
  created_at: "2026-12-28T10:00:00Z",
  revoked_by: null,
  revoked_at: null,
  active: true,
};

const organization: OrganizationDetail = {
  id: "01936f3e-1b2c-7d4e-8f5a-6b7c8d9e0f10",
  name: "Acme",
  created_at: "2026-11-02T09:15:00Z",
  require_mfa: true,
  members: [{ user_id: "u-1", email: "jane@acme.example", display_name: "Jane", role: "owner",
    joined_at: "2026-11-02T09:15:00Z", disabled: true, account_deletion: { request_id: "d-1",
      requested_at: "2026-12-29T08:30:00Z", cancellable_until: "2026-12-30T08:30:00Z" } }],
  sites: [
    { id: "s-1", name: "Shop", status: "active", created_at: "2026-11-02T09:20:00Z", hostnames: ["shop.acme.example"] },
    { id: "s-2", name: "Blog", status: "active", created_at: "2026-11-02T09:20:00Z", hostnames: ["blog.acme.example"] },
  ],
  plan: { id: "early_access", name: "Early access", entitlements: [{ feature: "events", quantity: 2_000_000 }],
    subscription_plan: { id: "early_access", name: "Early access" }, overridden: true },
  quotas: [{ scope: "production", state: "grace", events: 1_200_000, allowance: 1_000_000,
    period_starts_on: "2026-12-01", period_ends_on: "2026-12-31", grace_ends_at: "2027-01-03T00:00:00Z" }],
  overrides: [override],
  abuse_flags: [{ id: "f-1", category: "spam", note: "Referrer spam", created_by: "ada@staff.test",
    created_at: "2026-12-28T11:00:00Z", resolved_by: null, resolved_at: null, resolution: null }],
  support_grants: [{ id: "g-1", site_id: "s-1", note: "Ticket 4711", created_at: "2026-12-28T09:00:00Z",
    expires_at: "2026-12-30T09:00:00Z" }],
  suspensions: [{ id: "u-1", site_id: "s-2", reason: "Spam continues", notice: "Your blog sends spam.",
    abuse_flag_id: "f-1", created_by: "grace@staff.test", created_at: "2026-12-28T12:00:00Z", lifted_by: null,
    lifted_at: null, lift_reason: null, active: true }],
};

describe("OrganizationView", () => {
  it("shows the account metadata", () => {
    render(<OrganizationView organization={organization} plans={[]} admin={false} />);

    expect(screen.getByRole("heading", { level: 1, name: "Acme" })).toBeInTheDocument();
    expect(screen.getByText(/requires two-factor authentication/)).toBeInTheDocument();
    expect(screen.getByText(/override in force/)).toBeInTheDocument();
    expect(screen.getByText("jane@acme.example")).toBeInTheDocument();
    expect(screen.getByText("(deletion requested)")).toBeInTheDocument();
    expect(screen.getByText("shop.acme.example")).toBeInTheDocument();
    expect(screen.getByText("grace")).toBeInTheDocument();
    expect(screen.getByText("Referrer spam")).toBeInTheDocument();
  });

  it("lets support flag but not override, revoke or resolve", () => {
    render(<OrganizationView organization={organization} plans={[]} admin={false} />);

    expect(screen.getByRole("button", { name: "Flag" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Give override" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Revoke" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Resolve" })).not.toBeInTheDocument();
  });

  it("lets an admin override, revoke and resolve", () => {
    render(<OrganizationView organization={organization} plans={[]} admin />);

    expect(screen.getByRole("button", { name: "Give override" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Revoke" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Resolve" })).toBeInTheDocument();
    expect(screen.getByLabelText("Reason")).toBeRequired();
  });

  it("links to the analytics only of sites the customer granted access to", () => {
    render(<OrganizationView organization={organization} plans={[]} admin={false} />);

    expect(screen.getByRole("link", { name: "View with consent" })).toHaveAttribute("href",
      "/organizations/01936f3e-1b2c-7d4e-8f5a-6b7c8d9e0f10/sites/s-1");
    expect(screen.getByText("Not granted")).toBeInTheDocument();
    expect(screen.getByText("Ticket 4711")).toBeInTheDocument();
  });

  it("says when the customer granted no access", () => {
    render(<OrganizationView organization={{ ...organization, support_grants: [] }} plans={[]} admin={false} />);

    expect(screen.getByText(/has not granted support access/)).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "View with consent" })).not.toBeInTheDocument();
  });

  it("shows suspensions with their notice, and lets only admins suspend and lift", () => {
    const { unmount } = render(<OrganizationView organization={organization} plans={[]} admin={false} />);
    expect(screen.getByText("Spam continues")).toBeInTheDocument();
    expect(screen.getByText("Notice: Your blog sends spam.")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Suspend" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Lift" })).not.toBeInTheDocument();
    unmount();

    render(<OrganizationView organization={organization} plans={[]} admin />);
    expect(screen.getByRole("button", { name: "Suspend" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Lift" })).toBeInTheDocument();
    expect(screen.getByLabelText("Notice to the owners")).toBeRequired();
  });

  it("lets support cancel an account deletion during its grace period, with a reason", () => {
    const { unmount } = render(<OrganizationView organization={organization} plans={[]} admin={false} />);
    expect(screen.getByText(/Can be cancelled until/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Cancel deletion" })).toBeInTheDocument();
    expect(screen.getByLabelText("Why keep jane@acme.example")).toBeRequired();
    unmount();

    const kept = { ...organization, members: organization.members.map((member) => ({ ...member, disabled: false,
      account_deletion: null })) };
    render(<OrganizationView organization={kept} plans={[]} admin={false} />);
    expect(screen.queryByRole("button", { name: "Cancel deletion" })).not.toBeInTheDocument();
    expect(screen.queryByText("(deletion requested)")).not.toBeInTheDocument();
  });

  it("describes overrides", () => {
    expect(describeOverride(override, [])).toBe("events: 2,000,000");
    expect(describeOverride({ ...override, feature: null, quantity: null, plan_id: "growth" },
      [{ id: "growth", name: "Growth", default: false, entitlements: [] }])).toBe("Plan Growth");
  });
});

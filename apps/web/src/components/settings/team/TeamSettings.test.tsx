import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { Schemas } from "@openmetrics/api-client";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { MAX_INVITATIONS, TeamSettings } from "@/components/settings/team/TeamSettings";
import type { Team } from "@/lib/data/team";

const actions = vi.hoisted(() => ({
  inviteMember: vi.fn(),
  resendInvitation: vi.fn(),
  revokeInvitation: vi.fn(),
  changeMemberRole: vi.fn(),
  removeMember: vi.fn(),
  leaveOrganization: vi.fn(),
}));
vi.mock("@/lib/data/team-actions", () => actions);
const push = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({ useRouter: () => ({ push }) }));

const member = (userId: string, role: Schemas["Role"], name: string | null, email: string): Schemas["Member"] => ({
  user_id: userId,
  email,
  display_name: name,
  role,
  joined_at: "2026-12-20T10:00:00Z",
});

const invitation = (id: string, overrides: Partial<Schemas["Invitation"]> = {}): Schemas["Invitation"] => ({
  id,
  email: "grace@example.com",
  role: "editor",
  invited_by: "Ada Lovelace",
  status: "pending",
  expires_at: "2027-01-04T10:00:00Z",
  created_at: "2026-12-28T10:00:00Z",
  ...overrides,
});

const MEMBERS = [
  member("u-ada", "owner", "Ada Lovelace", "ada@example.com"),
  member("u-grace", "admin", "Grace Hopper", "grace@example.com"),
  member("u-alan", "viewer", null, "alan@example.com"),
];

const team = (overrides: Partial<Team> = {}): Team => ({
  organizationId: "org-1",
  organizationName: "Example Ltd",
  role: "owner",
  userId: "u-ada",
  members: MEMBERS,
  invitations: [invitation("i-1"), invitation("i-2", { email: "barbara@example.com", role: "owner", status: "expired" })],
  ...overrides,
});

const members = () => within(screen.getByRole("list", { name: "Members" })).getAllByRole("listitem");
const form = () => screen.getByRole("form", { name: "Invite someone" });

describe("Settings → Team", () => {
  beforeEach(() => {
    for (const action of Object.values(actions)) action.mockReset().mockResolvedValue({ ok: true, value: undefined });
    push.mockReset();
  });

  it("lists the members with their roles and marks the caller", () => {
    // GIVEN
    render(<TeamSettings team={team()} />);

    // THEN
    const rows = members();
    expect(rows).toHaveLength(3);
    expect(rows[0]).toHaveTextContent("Ada Lovelace(you)");
    expect(rows[0]).toHaveTextContent("ada@example.com · Joined Dec 20, 2026");
    expect(rows[2]).toHaveTextContent("alan@example.com");
    expect(within(rows[0]).queryByRole("combobox")).toBeNull();
    expect(within(rows[0]).getByText("Owner")).toBeInTheDocument();
    expect(within(rows[1]).getByRole("combobox", { name: "Role of Grace Hopper" })).toHaveValue("admin");
    expect(within(rows[0]).getByRole("button", { name: "Leave organization" })).toBeInTheDocument();
  });

  it("shows viewers and editors the members only, read-only", () => {
    // GIVEN
    render(<TeamSettings team={team({ role: "editor", userId: "u-alan", invitations: null })} />);

    // THEN
    expect(screen.getByText("Only owners and admins can invite people and change roles.")).toBeInTheDocument();
    expect(screen.queryByRole("form", { name: "Invite someone" })).toBeNull();
    expect(screen.queryByRole("combobox")).toBeNull();
    expect(screen.queryByRole("button", { name: /^Remove/ })).toBeNull();
    expect(screen.queryByRole("list", { name: "Open invitations" })).toBeNull();
    expect(within(members()[2]).getByRole("button", { name: "Leave organization" })).toBeInTheDocument();
  });

  it("lets admins change and remove everyone but owners, up to their own role", () => {
    // GIVEN
    render(<TeamSettings team={team({ role: "admin", userId: "u-grace" })} />);

    // THEN
    const [owner, self, viewer] = members();
    expect(within(owner).queryByRole("combobox")).toBeNull();
    expect(within(owner).queryByRole("button")).toBeNull();
    expect(within(self).queryByRole("combobox")).toBeNull();
    const role = within(viewer).getByRole("combobox", { name: "Role of alan@example.com" });
    expect(within(role).getAllByRole("option").map((option) => option.textContent)).toEqual(["Admin", "Editor", "Viewer"]);
    expect(within(form()).getAllByRole("option").map((option) => option.textContent)).toEqual(["Admin", "Editor", "Viewer"]);
  });

  it("invites an address with a role", async () => {
    // GIVEN
    const user = userEvent.setup();
    actions.inviteMember.mockResolvedValue({ ok: true, value: invitation("i-3") });
    render(<TeamSettings team={team()} />);

    // WHEN
    await user.type(within(form()).getByLabelText("Email address"), " grace@example.com ");
    await user.selectOptions(within(form()).getByLabelText("Role"), "admin");
    await user.click(within(form()).getByRole("button", { name: "Send invitation" }));

    // THEN
    await waitFor(() => expect(within(form()).getByRole("status")).toHaveTextContent("Invitation sent."));
    expect(actions.inviteMember).toHaveBeenCalledWith("org-1", { email: "grace@example.com", role: "admin" }, expect.any(String));
    expect(within(form()).getByLabelText("Email address")).toHaveValue("");
  });

  it("checks the address before sending and shows the API's refusal", async () => {
    // GIVEN
    const user = userEvent.setup();
    actions.inviteMember.mockResolvedValue({ ok: false, error: "team.inviteConflict", keepKey: false });
    render(<TeamSettings team={team()} />);
    const email = within(form()).getByLabelText("Email address");

    // WHEN
    await user.type(email, "not-an-address");
    await user.click(within(form()).getByRole("button", { name: "Send invitation" }));

    // THEN
    expect(within(form()).getByRole("status")).toHaveTextContent("Enter a valid email address.");
    expect(email).toHaveAttribute("aria-invalid", "true");
    expect(actions.inviteMember).not.toHaveBeenCalled();

    // WHEN
    await user.clear(email);
    await user.type(email, "ada@example.com");
    await user.click(within(form()).getByRole("button", { name: "Send invitation" }));

    // THEN
    await waitFor(() =>
      expect(within(form()).getByRole("status")).toHaveTextContent("This address is already a member or has an open invitation."),
    );
  });

  it("offers no form at the limit of open invitations", () => {
    // GIVEN
    const invitations = Array.from({ length: MAX_INVITATIONS }, (_, index) => invitation(`i-${index}`));
    render(<TeamSettings team={team({ invitations })} />);

    // THEN
    expect(screen.queryByRole("form", { name: "Invite someone" })).toBeNull();
    expect(screen.getByText(/has 50 open invitations/)).toBeInTheDocument();
  });

  it("changes a member's role", async () => {
    // GIVEN
    const user = userEvent.setup();
    render(<TeamSettings team={team()} />);

    // WHEN
    await user.selectOptions(screen.getByRole("combobox", { name: "Role of alan@example.com" }), "editor");

    // THEN
    await waitFor(() => expect(actions.changeMemberRole).toHaveBeenCalledWith("org-1", "u-alan", "editor", expect.any(String)));
  });

  it("explains why the last owner can't go", async () => {
    // GIVEN
    const user = userEvent.setup();
    actions.leaveOrganization.mockResolvedValue({ ok: false, error: "team.lastOwner", keepKey: false });
    render(<TeamSettings team={team()} />);

    // WHEN
    await user.click(within(members()[0]).getByRole("button", { name: "Leave organization" }));
    const confirm = screen.getByRole("group", { name: "Leave Example Ltd? You'll lose access to its websites." });
    await user.click(within(confirm).getByRole("button", { name: "Leave organization" }));

    // THEN
    await waitFor(() => expect(within(members()[0]).getByRole("alert")).toHaveTextContent("at least one owner"));
    expect(actions.leaveOrganization).toHaveBeenCalledWith("org-1", expect.any(String));
    expect(push).not.toHaveBeenCalled();
  });

  it("goes to the dashboard after leaving", async () => {
    // GIVEN
    const user = userEvent.setup();
    render(<TeamSettings team={team({ role: "viewer", userId: "u-alan", invitations: null })} />);

    // WHEN
    await user.click(within(members()[2]).getByRole("button", { name: "Leave organization" }));
    await user.click(within(screen.getByRole("group")).getByRole("button", { name: "Leave organization" }));

    // THEN
    await waitFor(() => expect(push).toHaveBeenCalledWith("/"));
  });

  it("removes a member after confirming", async () => {
    // GIVEN
    const user = userEvent.setup();
    render(<TeamSettings team={team()} />);

    // WHEN
    await user.click(screen.getByRole("button", { name: "Remove Grace Hopper" }));
    const confirm = screen.getByRole("group", { name: "Remove Grace Hopper from the organization?" });
    await user.click(within(confirm).getByRole("button", { name: "Remove" }));

    // THEN
    await waitFor(() => expect(actions.removeMember).toHaveBeenCalledWith("org-1", "u-grace", expect.any(String)));
    expect(actions.leaveOrganization).not.toHaveBeenCalled();
  });

  it("lists open invitations and resends and revokes them", async () => {
    // GIVEN
    const user = userEvent.setup();
    actions.resendInvitation.mockResolvedValue({ ok: true, value: invitation("i-1") });
    render(<TeamSettings team={team()} />);
    const rows = within(screen.getByRole("list", { name: "Open invitations" })).getAllByRole("listitem");

    // THEN
    expect(rows[0]).toHaveTextContent("grace@example.comEditor");
    expect(rows[0]).toHaveTextContent("Expires Jan 4, 2027 · Invited by Ada Lovelace");
    expect(rows[1]).toHaveTextContent("barbara@example.comOwnerExpired");

    // WHEN
    await user.click(within(rows[0]).getByRole("button", { name: "Resend grace@example.com" }));

    // THEN
    await waitFor(() => expect(within(rows[0]).getByRole("status")).toHaveTextContent("Sent again with a new link."));
    expect(actions.resendInvitation).toHaveBeenCalledWith("org-1", "i-1", expect.any(String));

    // WHEN
    await user.click(within(rows[1]).getByRole("button", { name: "Revoke barbara@example.com" }));
    const confirm = screen.getByRole("group", { name: "Revoke the invitation to barbara@example.com? Its link stops working." });
    await user.click(within(confirm).getByRole("button", { name: "Revoke" }));

    // THEN
    await waitFor(() => expect(actions.revokeInvitation).toHaveBeenCalledWith("org-1", "i-2", expect.any(String)));
  });

  it("lets admins revoke but not resend an owner's invitation", () => {
    // GIVEN
    render(<TeamSettings team={team({ role: "admin", userId: "u-grace" })} />);

    // THEN
    const owners = within(screen.getByRole("list", { name: "Open invitations" })).getAllByRole("listitem")[1];
    expect(within(owners).queryByRole("button", { name: /^Resend/ })).toBeNull();
    expect(within(owners).getByRole("button", { name: "Revoke barbara@example.com" })).toBeInTheDocument();
  });

  it("says when the lists could not be loaded", () => {
    // GIVEN
    render(<TeamSettings team={team({ members: null, invitations: null })} />);

    // THEN
    expect(screen.getByText("The members couldn't be loaded. Try again in a moment.")).toBeInTheDocument();
    expect(screen.getByText("The invitations couldn't be loaded. Try again in a moment.")).toBeInTheDocument();
  });

  it("says so without an organization", () => {
    render(<TeamSettings />);
    expect(screen.getByText("You're not a member of an organization.")).toBeInTheDocument();
  });
});

import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { InvitationAccept } from "@/components/invitations/InvitationAccept";

const actions = vi.hoisted(() => ({ describeInvitation: vi.fn(), acceptInvitation: vi.fn() }));
vi.mock("@/lib/data/team-actions", () => actions);

const TOKEN = "kq3V9xZr1mT8pW2sY6bN4cH0fJ7dL5aQ9eR3uI1oP2g";
const PREVIEW = {
  organization_name: "Example Ltd",
  role: "editor",
  email: "grace@example.com",
  invited_by: "Ada Lovelace",
  expires_at: "2027-01-04T10:00:00Z",
};
const ORGANIZATION = { id: "org-1", name: "Example Ltd", role: "editor", created_at: "2026-12-13T09:00:00Z" };

describe("the invitation page", () => {
  beforeEach(() => {
    sessionStorage.clear();
    window.history.replaceState(null, "", "/invitations/accept");
    actions.describeInvitation.mockReset().mockResolvedValue({ ok: true, value: PREVIEW });
    actions.acceptInvitation.mockReset().mockResolvedValue({ ok: true, value: ORGANIZATION });
  });

  it("shows the offer from the link and joins only when the button is pressed", async () => {
    // GIVEN
    const user = userEvent.setup();
    window.history.replaceState(null, "", `/invitations/accept#token=${TOKEN}`);

    // WHEN
    render(<InvitationAccept />);

    // THEN
    expect(await screen.findByText("Ada Lovelace invited you to join Example Ltd as Editor.")).toBeInTheDocument();
    expect(screen.getByText("The invitation is for grace@example.com and is valid until Jan 4, 2027.")).toBeInTheDocument();
    expect(actions.describeInvitation).toHaveBeenCalledWith(TOKEN);
    expect(actions.acceptInvitation).not.toHaveBeenCalled();
    expect(window.location.hash).toBe("");

    // WHEN
    await user.click(screen.getByRole("button", { name: "Join Example Ltd" }));

    // THEN
    await waitFor(() => expect(screen.getByRole("status")).toHaveTextContent("You joined Example Ltd as Editor."));
    expect(actions.acceptInvitation).toHaveBeenCalledWith(TOKEN, expect.any(String));
    expect(screen.getByRole("link", { name: "Go to the dashboard" })).toHaveAttribute("href", "/");
    expect(sessionStorage.length).toBe(0);
  });

  it("uses the token the sign-in page kept", async () => {
    // GIVEN
    sessionStorage.setItem("om.invitation", TOKEN);

    // WHEN
    render(<InvitationAccept />);

    // THEN
    expect(await screen.findByRole("button", { name: "Join Example Ltd" })).toBeInTheDocument();
    expect(actions.describeInvitation).toHaveBeenCalledWith(TOKEN);
  });

  it("names an invitation without its inviter", async () => {
    // GIVEN
    sessionStorage.setItem("om.invitation", TOKEN);
    actions.describeInvitation.mockResolvedValue({ ok: true, value: { ...PREVIEW, invited_by: null } });

    // WHEN
    render(<InvitationAccept />);

    // THEN
    expect(await screen.findByText("You're invited to join Example Ltd as Editor.")).toBeInTheDocument();
  });

  it("says when there is no token", async () => {
    render(<InvitationAccept />);
    expect(await screen.findByRole("alert")).toHaveTextContent("This invitation link doesn't work.");
    expect(actions.describeInvitation).not.toHaveBeenCalled();
  });

  it("forgets a link that cannot work", async () => {
    // GIVEN
    sessionStorage.setItem("om.invitation", TOKEN);
    actions.describeInvitation.mockResolvedValue({ ok: false, error: "invitation.unknown", keepKey: false });

    // WHEN
    render(<InvitationAccept />);

    // THEN
    expect(await screen.findByRole("alert")).toHaveTextContent("It may have expired");
    expect(sessionStorage.getItem("om.invitation")).toBeNull();
  });

  it("keeps the link when the invitation is for another address, so the right account can use it", async () => {
    // GIVEN
    const user = userEvent.setup();
    sessionStorage.setItem("om.invitation", TOKEN);
    actions.acceptInvitation.mockResolvedValue({ ok: false, error: "invitation.otherAddress", keepKey: false });
    render(<InvitationAccept />);

    // WHEN
    await user.click(await screen.findByRole("button", { name: "Join Example Ltd" }));

    // THEN
    expect(await screen.findByRole("alert")).toHaveTextContent("This invitation is for another email address.");
    expect(sessionStorage.getItem("om.invitation")).toBe(TOKEN);
    expect(screen.getByRole("button", { name: "Join Example Ltd" })).toBeEnabled();
  });
});

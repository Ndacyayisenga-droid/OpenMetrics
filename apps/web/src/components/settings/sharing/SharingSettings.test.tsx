import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { Schemas } from "@openmetrics/api-client";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { endOfDay, MAX_LINKS, SharingSettings } from "@/components/settings/sharing/SharingSettings";

const actions = vi.hoisted(() => ({ createSharedLink: vi.fn(), revokeSharedLink: vi.fn() }));
vi.mock("@/lib/data/shared-link-actions", () => actions);

const TOKEN = "kq3V9xZr1mT8pW2sY6bN4cH0fJ7dL5aQ9eR3uI1oP2g";

const link = (id: string, overrides: Partial<Schemas["SharedLink"]> = {}): Schemas["SharedLink"] => ({
  id,
  site_id: "site-1",
  name: "Board",
  sections: ["traffic", "pages"],
  password_protected: false,
  expires_at: null,
  created_at: "2026-12-27T10:00:00Z",
  last_viewed_at: null,
  ...overrides,
});

const form = () => screen.getByRole("form", { name: "New shared dashboard" });

describe("endOfDay", () => {
  it("lets a link work through the whole day it names", () => {
    const end = new Date(endOfDay("2027-03-14"));
    expect([end.getFullYear(), end.getMonth(), end.getDate(), end.getHours(), end.getMinutes()]).toEqual([2027, 2, 14, 23, 59]);
  });
});

describe("Settings → Sharing", () => {
  beforeEach(() => {
    actions.createSharedLink.mockReset().mockResolvedValue({ ok: true, value: { token: TOKEN } });
    actions.revokeSharedLink.mockReset().mockResolvedValue({ ok: true, value: undefined });
  });

  it("lists each link with its views, password, expiry and last view", () => {
    // GIVEN
    render(
      <SharingSettings
        siteId="site-1"
        siteName="example.com"
        canManage
        links={[
          link("l-1"),
          link("l-2", {
            name: "Client",
            sections: ["goals"],
            password_protected: true,
            expires_at: "2020-01-01T00:00:00Z",
            last_viewed_at: "2026-12-27T11:00:00Z",
          }),
        ]}
      />,
    );

    // THEN
    const rows = within(screen.getByRole("list", { name: "Shared dashboards" })).getAllByRole("listitem");
    expect(rows[0]).toHaveTextContent("Board");
    expect(rows[0]).toHaveTextContent("Traffic, Pages");
    expect(rows[0]).toHaveTextContent("Never expires · not viewed yet");
    expect(rows[0]).not.toHaveTextContent("Expired");
    expect(rows[1]).toHaveTextContent("ClientPasswordExpired");
    expect(rows[1]).toHaveTextContent("Goals");
    expect(rows[1]).toHaveTextContent("last viewed");
  });

  it("creates a link with the chosen views, password and expiry, and shows the full link once", async () => {
    // GIVEN
    const user = userEvent.setup();
    render(<SharingSettings siteId="site-1" siteName="example.com" canManage links={[]} />);
    expect(screen.getByText("No dashboards are shared yet.")).toBeInTheDocument();

    // WHEN
    await user.type(within(form()).getByLabelText("Name"), "  Board  ");
    await user.type(within(form()).getByLabelText("Password (optional)"), "correct horse");
    await user.type(within(form()).getByLabelText("Expires (optional)"), "2027-03-14");
    await user.click(within(form()).getByRole("checkbox", { name: /^Pages/ }));
    await user.click(within(form()).getByRole("checkbox", { name: /^Goals/ }));
    await user.click(within(form()).getByRole("button", { name: "Create link" }));

    // THEN
    await waitFor(() => expect(actions.createSharedLink).toHaveBeenCalledOnce());
    expect(actions.createSharedLink).toHaveBeenCalledWith(
      "site-1",
      { name: "Board", sections: ["traffic", "sources", "goals"], password: "correct horse", expires_at: endOfDay("2027-03-14") },
      expect.any(String),
    );
    expect(await screen.findByLabelText("The new link")).toHaveTextContent(`${window.location.origin}/share/${TOKEN}`);
    expect(within(form()).getByLabelText("Name")).toHaveValue("");
    expect(within(form()).getByLabelText("Password (optional)")).toHaveValue("");
  });

  it("sends no password and no expiry when none is given", async () => {
    // GIVEN
    const user = userEvent.setup();
    render(<SharingSettings siteId="site-1" canManage links={[]} />);

    // WHEN
    await user.type(within(form()).getByLabelText("Name"), "Board");
    await user.click(within(form()).getByRole("button", { name: "Create link" }));

    // THEN
    await waitFor(() =>
      expect(actions.createSharedLink).toHaveBeenCalledWith(
        "site-1",
        { name: "Board", sections: ["traffic", "sources", "pages"], password: null, expires_at: null },
        expect.any(String),
      ),
    );
  });

  it.each([
    ["no name", async () => {}, "Enter a name for the link."],
    ["no view", async (user: ReturnType<typeof userEvent.setup>) => {
      await user.type(within(form()).getByLabelText("Name"), "Board");
      for (const name of [/^Traffic/, /^Sources/, /^Pages/]) await user.click(within(form()).getByRole("checkbox", { name }));
    }, "Choose at least one view to share."],
    ["a short password", async (user: ReturnType<typeof userEvent.setup>) => {
      await user.type(within(form()).getByLabelText("Name"), "Board");
      await user.type(within(form()).getByLabelText("Password (optional)"), "short");
    }, "A password has 8 to 128 characters."],
  ])("refuses %s before sending", async (_, fill, message) => {
    // GIVEN
    const user = userEvent.setup();
    render(<SharingSettings siteId="site-1" canManage links={[]} />);

    // WHEN
    await fill(user);
    await user.click(within(form()).getByRole("button", { name: "Create link" }));

    // THEN
    expect(await within(form()).findByText(message)).toBeInTheDocument();
    expect(actions.createSharedLink).not.toHaveBeenCalled();
  });

  it("explains a refusal of the server and keeps the form", async () => {
    // GIVEN
    actions.createSharedLink.mockResolvedValue({ ok: false, error: "sharing.nameInvalid", nameField: true, keepKey: false });
    const user = userEvent.setup();
    render(<SharingSettings siteId="site-1" canManage links={[]} />);

    // WHEN
    await user.type(within(form()).getByLabelText("Name"), "Board");
    await user.click(within(form()).getByRole("button", { name: "Create link" }));

    // THEN
    expect(await within(form()).findByText("A name has 1 to 60 characters.")).toBeInTheDocument();
    expect(within(form()).getByLabelText("Name")).toHaveAttribute("aria-invalid", "true");
    expect(within(form()).getByLabelText("Name")).toHaveValue("Board");
    expect(screen.queryByLabelText("The new link")).not.toBeInTheDocument();
  });

  it("revokes a link only after confirming, and explains a failure", async () => {
    // GIVEN
    actions.revokeSharedLink.mockResolvedValueOnce({ ok: false, error: "sharing.revokeFailed", keepKey: true });
    const user = userEvent.setup();
    render(<SharingSettings siteId="site-1" canManage links={[link("l-1"), link("l-2", { name: "Client" })]} />);

    // WHEN
    await user.click(screen.getByRole("button", { name: "Revoke Client" }));
    const confirm = screen.getByRole("group", { name: "Revoke “Client”? The link stops working at once." });
    await user.click(within(confirm).getByRole("button", { name: "Revoke" }));

    // THEN
    expect(await screen.findByText("The link couldn’t be revoked. Try again.")).toBeInTheDocument();
    expect(actions.revokeSharedLink).toHaveBeenCalledWith("site-1", "l-2", expect.any(String));

    // WHEN
    await user.click(within(confirm).getByRole("button", { name: "Revoke" }));

    // THEN: the retry keeps the key
    await waitFor(() => expect(actions.revokeSharedLink).toHaveBeenCalledTimes(2));
    expect(actions.revokeSharedLink.mock.calls[1][2]).toBe(actions.revokeSharedLink.mock.calls[0][2]);
  });

  it("cancels revoking", async () => {
    // GIVEN
    const user = userEvent.setup();
    render(<SharingSettings siteId="site-1" canManage links={[link("l-1")]} />);

    // WHEN
    await user.click(screen.getByRole("button", { name: "Revoke Board" }));
    await user.click(screen.getByRole("button", { name: "Cancel" }));

    // THEN
    expect(actions.revokeSharedLink).not.toHaveBeenCalled();
    expect(screen.queryByRole("group", { name: /^Revoke/ })).not.toBeInTheDocument();
  });

  it("hides the form at the limit, explains a list that didn't load, and is for admins only", () => {
    const full = Array.from({ length: MAX_LINKS }, (_, i) => link(`l-${i}`));
    const { rerender } = render(<SharingSettings siteId="site-1" canManage links={full} />);
    expect(screen.queryByRole("form")).not.toBeInTheDocument();
    expect(screen.getByText(/up to 50 shared dashboards/)).toBeInTheDocument();

    rerender(<SharingSettings siteId="site-1" canManage links={null} />);
    expect(screen.getByText("The shared dashboards couldn’t be loaded. Reload the page.")).toBeInTheDocument();

    rerender(<SharingSettings siteId="site-1" canManage={false} links={null} />);
    expect(screen.getByText("Only admins and owners share dashboards.")).toBeInTheDocument();
    expect(screen.queryByRole("form")).not.toBeInTheDocument();

    rerender(<SharingSettings canManage links={null} />);
    expect(screen.getByText(/Add a website first/)).toBeInTheDocument();
  });
});

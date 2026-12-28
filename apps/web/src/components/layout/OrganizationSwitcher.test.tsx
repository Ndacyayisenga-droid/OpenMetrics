import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { Schemas } from "@openmetrics/api-client";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { OrganizationSwitcher } from "@/components/layout/OrganizationSwitcher";

const actions = vi.hoisted(() => ({ selectOrganization: vi.fn(), createOrganization: vi.fn() }));
vi.mock("@/lib/data/organization-actions", () => actions);
const router = vi.hoisted(() => ({ push: vi.fn(), refresh: vi.fn() }));
vi.mock("next/navigation", () => ({ useRouter: () => router }));

const organizations: Schemas["Organization"][] = [
  { id: "org-1", name: "Example Ltd", role: "owner", require_mfa: false, created_at: "2026-12-13T09:00:00Z" },
  { id: "org-2", name: "Riverside Bakery", role: "viewer", require_mfa: false, created_at: "2026-12-20T09:00:00Z" },
];

const trigger = () => screen.getByRole("button", { name: /^Organization:/ });

describe("OrganizationSwitcher", () => {
  beforeEach(() => {
    actions.selectOrganization.mockReset().mockResolvedValue({ ok: true, value: undefined });
    actions.createOrganization.mockReset().mockResolvedValue({ ok: true, value: organizations[1] });
    router.push.mockReset();
    router.refresh.mockReset();
  });

  it("names the organization shown, keeping its visible name", () => {
    render(<OrganizationSwitcher organizations={organizations} currentId="org-2" />);
    expect(trigger()).toHaveAccessibleName(/^Organization:\s*Riverside Bakery$/);
  });

  it("shows the first organization without a known choice", () => {
    render(<OrganizationSwitcher organizations={organizations} currentId="gone" />);
    expect(trigger()).toHaveAccessibleName(/^Organization:\s*Example Ltd$/);
  });

  it("lists every organization with the user's role and switches to another, then opens the dashboard", async () => {
    // GIVEN
    const user = userEvent.setup();
    render(<OrganizationSwitcher organizations={organizations} currentId="org-1" />);

    // WHEN
    await user.click(trigger());

    // THEN
    const items = await screen.findAllByRole("menuitemradio");
    expect(items.map((item) => item.textContent)).toEqual(["Example LtdOwner", "Riverside BakeryViewer"]);
    expect(items[0]).toHaveAttribute("aria-checked", "true");

    // WHEN
    await user.click(items[1]);

    // THEN
    await waitFor(() => expect(router.push).toHaveBeenCalledWith("/"));
    expect(actions.selectOrganization).toHaveBeenCalledWith("org-2");
    expect(router.refresh).toHaveBeenCalled();
  });

  it("says when the switch was refused", async () => {
    // GIVEN
    const user = userEvent.setup();
    actions.selectOrganization.mockResolvedValue({ ok: false, error: "organizations.notFound", keepKey: false });
    render(<OrganizationSwitcher organizations={organizations} currentId="org-1" />);

    // WHEN
    await user.click(trigger());
    await user.click(await screen.findByRole("menuitemradio", { name: /Riverside Bakery/ }));

    // THEN
    expect(await screen.findByRole("alert")).toHaveTextContent("no longer a member");
    expect(router.push).not.toHaveBeenCalled();
  });

  it("creates an organization in a dialog and opens it", async () => {
    // GIVEN
    const user = userEvent.setup();
    render(<OrganizationSwitcher organizations={organizations} currentId="org-1" />);

    // WHEN
    await user.click(trigger());
    await user.click(await screen.findByRole("menuitem", { name: "Create organization" }));
    const dialog = await screen.findByRole("dialog", { name: "Create an organization" });
    await user.type(within(dialog).getByLabelText("Name"), "Client Ltd");
    await user.click(within(dialog).getByRole("button", { name: "Create" }));

    // THEN
    await waitFor(() => expect(router.push).toHaveBeenCalledWith("/"));
    expect(actions.createOrganization).toHaveBeenCalledWith("Client Ltd", expect.any(String));
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
  });

  it("explains a refused name in the dialog", async () => {
    // GIVEN
    const user = userEvent.setup();
    actions.createOrganization.mockResolvedValue({ ok: false, error: "organizations.limit", keepKey: false });
    render(<OrganizationSwitcher organizations={organizations} currentId="org-1" />);

    // WHEN
    await user.click(trigger());
    await user.click(await screen.findByRole("menuitem", { name: "Create organization" }));
    const dialog = await screen.findByRole("dialog");
    await user.type(within(dialog).getByLabelText("Name"), "One more");
    await user.click(within(dialog).getByRole("button", { name: "Create" }));

    // THEN
    expect(await within(dialog).findByRole("alert")).toHaveTextContent("You own 20 organizations");
    expect(router.push).not.toHaveBeenCalled();
  });
});

import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { SettingsView } from "@/components/settings/SettingsView";

const deleteAccount = vi.hoisted(() => vi.fn());
vi.mock("@/lib/data/account-actions", () => ({ deleteAccount }));

const account = {
  name: "Ada",
  fullName: "Ada Lovelace",
  email: "ada@example.com",
  initial: "A",
  accountManagementUrl: "https://idp.example/ui/console/users/me",
};

beforeEach(() => deleteAccount.mockReset());

describe("SettingsView, General", () => {
  it("shows the profile and links to the identity provider's account page", () => {
    render(<SettingsView account={account} />);

    expect(screen.getByText("Ada Lovelace")).toBeInTheDocument();
    expect(screen.getByText("ada@example.com")).toBeInTheDocument();
    const link = screen.getByRole("link", { name: /Password, passkeys and two-factor authentication/ });
    expect(link).toHaveAttribute("href", "https://idp.example/ui/console/users/me");
    expect(link).toHaveAttribute("target", "_blank");
    expect(link).toHaveAttribute("rel", "noopener noreferrer");
  });

  it("deletes the account only after the confirmation", async () => {
    // GIVEN
    deleteAccount.mockResolvedValue({ ok: true });
    render(<SettingsView account={account} />);

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Delete account" }));
    const dialog = await screen.findByRole("dialog", { name: "Delete your account?" });

    // THEN
    expect(deleteAccount).not.toHaveBeenCalled();
    await userEvent.click(within(dialog).getByRole("button", { name: "Delete my account" }));
    expect(deleteAccount).toHaveBeenCalledWith(expect.stringMatching(/^[0-9a-f-]{36}$/));
  });

  it("keeps the dialog open with the reason when the deletion is refused, and retries with a new key", async () => {
    // GIVEN
    deleteAccount.mockResolvedValue({ ok: false, error: "settingsPage.deleteAccountConflict", keepKey: false });
    render(<SettingsView account={account} />);
    await userEvent.click(screen.getByRole("button", { name: "Delete account" }));
    const dialog = await screen.findByRole("dialog", { name: "Delete your account?" });

    // WHEN: confirmed, refused, then confirmed again (the button reads "Deleting…" while a request is pending)
    await userEvent.click(within(dialog).getByRole("button", { name: "Delete my account" }));
    expect(await within(dialog).findByRole("alert")).toHaveTextContent(
      "You are the only owner of an organization with other members.",
    );
    await userEvent.click(await within(dialog).findByRole("button", { name: "Delete my account" }));

    // THEN
    await vi.waitFor(() => expect(deleteAccount).toHaveBeenCalledTimes(2));
    const [[first], [second]] = deleteAccount.mock.calls;
    expect(second).not.toBe(first);
    expect(within(dialog).getByRole("alert")).toHaveTextContent("You are the only owner of an organization with other members.");
  });

  it("does nothing when the dialog is cancelled", async () => {
    render(<SettingsView account={account} />);

    await userEvent.click(screen.getByRole("button", { name: "Delete account" }));
    await userEvent.click(within(await screen.findByRole("dialog")).getByRole("button", { name: "Cancel" }));

    await vi.waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    expect(deleteAccount).not.toHaveBeenCalled();
  });
});

describe("SettingsView, privacy", () => {
  const settings = {
    siteId: "site-1",
    name: "Shop",
    retentionMonths: 12 as const,
    hostnames: ["shop.example.com"],
    privacy: { excluded_paths: ["/admin/**"], excluded_ip_ranges: [], respect_dnt: true, location_precision: "region" as const },
    canManage: true,
  };

  it("opens on the privacy tab with every setting of the current website", () => {
    // WHEN
    render(<SettingsView account={account} privacy={settings} tab="privacy" />);

    // THEN
    expect(screen.getByRole("tab", { name: "Privacy", selected: true })).toBeInTheDocument();
    expect(screen.getByText(/Privacy settings of Shop/)).toBeInTheDocument();
    expect(screen.getByLabelText("Keep data for")).toHaveValue("12");
    expect(screen.getByRole("radio", { name: /^Region/ })).toBeChecked();
    expect(screen.getByRole("switch", { name: "Honour Do-Not-Track and Global Privacy Control" })).toBeChecked();
    expect(screen.getByLabelText("Excluded pages")).toHaveValue("/admin/**");
    expect(screen.getByText(/localStorage.setItem/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Save exclusions" })).toBeInTheDocument();
    expect(screen.queryByText(/Only owners and admins/)).not.toBeInTheDocument();
  });

  it("shows the settings read-only to members who may not change them", () => {
    // WHEN
    render(<SettingsView account={account} privacy={{ ...settings, canManage: false }} tab="privacy" />);

    // THEN
    expect(screen.getByText(/Only owners and admins/)).toBeInTheDocument();
    expect(screen.getByLabelText("Keep data for")).toBeDisabled();
    expect(screen.getByRole("radio", { name: /^Region/ })).toBeDisabled();
    expect(screen.getByRole("switch", { name: "Honour Do-Not-Track and Global Privacy Control" })).toHaveAttribute(
      "aria-disabled",
      "true",
    );
    expect(screen.getByLabelText("Excluded pages")).toHaveAttribute("readonly");
    expect(screen.queryByRole("button", { name: /^Save/ })).not.toBeInTheDocument();
  });

  it("asks for a website when there is none", () => {
    render(<SettingsView account={account} tab="privacy" />);
    expect(screen.getByText("Add a website to choose its privacy settings.")).toBeInTheDocument();
  });
});

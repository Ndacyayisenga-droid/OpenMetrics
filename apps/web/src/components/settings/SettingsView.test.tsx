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
  // The facts of the privacy method (docs/legal/privacy-assessment.md), not settings the product does not have.
  it("shows the privacy facts and no claims the method does not make", () => {
    render(<SettingsView account={account} />);

    expect(screen.getByText("24 months")).toBeInTheDocument();
    expect(screen.getByText("Never stored")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "How Open Metrics processes visitor data" })).toHaveAttribute("href", "/docs/privacy");
    expect(document.body.textContent).not.toMatch(/anonymi|do not track|14 months/i);
  });
});

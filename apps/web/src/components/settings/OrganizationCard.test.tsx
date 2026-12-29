import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { OrganizationCard } from "@/components/settings/OrganizationCard";

const renameOrganization = vi.hoisted(() => vi.fn());
const deleteOrganization = vi.hoisted(() => vi.fn());
vi.mock("@/lib/data/organization-actions", () => ({ renameOrganization, deleteOrganization }));
const router = vi.hoisted(() => ({ replace: vi.fn(), refresh: vi.fn() }));
vi.mock("next/navigation", () => ({ useRouter: () => router }));

const ORG = "0193c2a0-1b2c-7d3e-8f4a-5b6c7d8e9f00";

beforeEach(() => {
  renameOrganization.mockReset();
  deleteOrganization.mockReset();
  router.replace.mockReset();
});

describe("OrganizationCard", () => {
  it("renames the organization for an owner", async () => {
    // GIVEN
    renameOrganization.mockResolvedValue({ ok: true, value: { id: ORG, name: "Client Ltd" } });
    render(<OrganizationCard organization={{ id: ORG, name: "Acme", canRename: true }} />);
    const save = screen.getByRole("button", { name: "Save changes" });
    expect(save).toBeDisabled();

    // WHEN
    const input = screen.getByLabelText("Organization name");
    await userEvent.clear(input);
    await userEvent.type(input, " Client Ltd ");
    await userEvent.click(save);

    // THEN
    expect(renameOrganization).toHaveBeenCalledWith(ORG, "Client Ltd", expect.stringMatching(/^[0-9a-f-]{36}$/));
    expect(await screen.findByRole("status")).toHaveTextContent("Changes saved.");
    expect(screen.getByRole("button", { name: "Save changes" })).toBeDisabled();
  });

  it("checks the name before saving", async () => {
    render(<OrganizationCard organization={{ id: ORG, name: "Acme", canRename: true }} />);

    await userEvent.clear(screen.getByLabelText("Organization name"));
    await userEvent.type(screen.getByLabelText("Organization name"), "   ");
    await userEvent.click(screen.getByRole("button", { name: "Save changes" }));

    expect(renameOrganization).not.toHaveBeenCalled();
    expect(screen.getByText("Enter a name of 1 to 100 characters.")).toBeInTheDocument();
  });

  it("shows why a rename was refused", async () => {
    renameOrganization.mockResolvedValue({ ok: false, error: "organizations.renameFailed", keepKey: true });
    render(<OrganizationCard organization={{ id: ORG, name: "Acme", canRename: true }} />);

    await userEvent.type(screen.getByLabelText("Organization name"), " GmbH");
    await userEvent.click(screen.getByRole("button", { name: "Save changes" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("The organization couldn't be renamed. Try again.");
  });

  it("deletes the organization only once the owner typed its name", async () => {
    // GIVEN
    deleteOrganization.mockResolvedValue({ ok: true, value: undefined });
    render(<OrganizationCard organization={{ id: ORG, name: "Acme", canRename: true }} />);
    await userEvent.click(screen.getByRole("button", { name: "Delete organization" }));
    const dialog = await screen.findByRole("dialog", { name: "Delete Acme?" });
    const confirm = within(dialog).getByRole("button", { name: "Delete organization" });
    expect(confirm).toBeDisabled();

    // WHEN
    await userEvent.type(within(dialog).getByLabelText("Type Acme to confirm"), "Acme");
    await userEvent.click(confirm);

    // THEN
    expect(deleteOrganization).toHaveBeenCalledWith(ORG, expect.stringMatching(/^[0-9a-f-]{36}$/));
    expect(router.replace).toHaveBeenCalledWith("/");
  });

  it("keeps the dialog open with the reason when the deletion is refused", async () => {
    deleteOrganization.mockResolvedValue({ ok: false, error: "organizations.deleteOnly", keepKey: false });
    render(<OrganizationCard organization={{ id: ORG, name: "Acme", canRename: true }} />);
    await userEvent.click(screen.getByRole("button", { name: "Delete organization" }));
    const dialog = await screen.findByRole("dialog", { name: "Delete Acme?" });

    await userEvent.type(within(dialog).getByLabelText("Type Acme to confirm"), "Acme{Enter}");

    expect(await within(dialog).findByRole("alert")).toHaveTextContent("This is your only organization.");
    expect(router.replace).not.toHaveBeenCalled();
  });

  it("only shows the name to members who are not owners", () => {
    render(<OrganizationCard organization={{ id: ORG, name: "Acme", canRename: false }} />);

    expect(screen.getByText("Acme")).toBeInTheDocument();
    expect(screen.queryByRole("textbox")).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Delete organization" })).not.toBeInTheDocument();
    expect(screen.getByText("Only an owner can rename the organization.")).toBeInTheDocument();
  });
});

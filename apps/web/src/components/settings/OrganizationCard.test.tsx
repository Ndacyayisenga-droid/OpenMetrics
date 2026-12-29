import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { OrganizationCard } from "@/components/settings/OrganizationCard";

const renameOrganization = vi.hoisted(() => vi.fn());
vi.mock("@/lib/data/organization-actions", () => ({ renameOrganization }));

const ORG = "0193c2a0-1b2c-7d3e-8f4a-5b6c7d8e9f00";

beforeEach(() => renameOrganization.mockReset());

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

  it("only shows the name to members who are not owners", () => {
    render(<OrganizationCard organization={{ id: ORG, name: "Acme", canRename: false }} />);

    expect(screen.getByText("Acme")).toBeInTheDocument();
    expect(screen.queryByRole("textbox")).not.toBeInTheDocument();
    expect(screen.getByText("Only an owner can rename the organization.")).toBeInTheDocument();
  });
});

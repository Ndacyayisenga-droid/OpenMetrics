import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import type { Schemas } from "@openmetrics/api-client";
import { ApiKeysPanel } from "@/components/developers/ApiKeysPanel";

const actions = vi.hoisted(() => ({ createApiKey: vi.fn(), rotateApiKey: vi.fn(), revokeApiKey: vi.fn() }));
vi.mock("@/lib/data/api-key-actions", () => actions);

const CHECKOUT: Schemas["ApiKey"] = {
  id: "key-1",
  name: "Checkout service",
  prefix: "om_sk_7Hq2LmZ9",
  scopes: ["events:write"],
  created_at: "2026-12-25T09:30:00Z",
  last_used_at: "2026-12-25T10:42:00Z",
  previous_key_expires_at: null,
};
const REPORTING: Schemas["ApiKey"] = {
  id: "key-2",
  name: "Reporting job",
  prefix: "om_sk_Pw4xC8vN",
  scopes: ["stats:read"],
  created_at: "2026-12-25T11:00:00Z",
  last_used_at: null,
  previous_key_expires_at: "2026-12-26T12:00:00Z",
};
const SECRET = "om_sk_Xe5Rt1YuvW6xY7zA8bC9dE0fG1hI2jK3lM4nO5pQ";

const renderPanel = (keys: Schemas["ApiKey"][] = [CHECKOUT, REPORTING], canManage = true) =>
  render(<ApiKeysPanel organizationId="org-1" keys={keys} canManage={canManage} />);

describe("ApiKeysPanel", () => {
  beforeEach(() => {
    actions.createApiKey.mockReset().mockResolvedValue({ ok: true, key: CHECKOUT, secret: SECRET });
    actions.rotateApiKey.mockReset().mockResolvedValue({ ok: true, key: CHECKOUT, secret: SECRET });
    actions.revokeApiKey.mockReset().mockResolvedValue({ ok: true });
  });

  it("shows other members the keys without the controls to change them", () => {
    renderPanel([CHECKOUT, REPORTING], false);

    expect(within(screen.getByRole("list", { name: "API keys" })).getAllByRole("listitem")).toHaveLength(2);
    expect(screen.getByText("Only owners and admins of the organization can create, rotate or revoke keys.")).toBeInTheDocument();
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
  });

  it("lists each key with its prefix, scopes and last use, never a secret", () => {
    renderPanel();

    const list = screen.getByRole("list", { name: "API keys" });
    const [checkout, reporting] = within(list).getAllByRole("listitem");
    expect(checkout).toHaveTextContent("Checkout service");
    expect(checkout).toHaveTextContent("om_sk_7Hq2LmZ9…");
    expect(checkout).toHaveTextContent("events:write");
    expect(reporting).toHaveTextContent("stats:read");
    expect(reporting).toHaveTextContent("Last usedNever");
    expect(reporting).toHaveTextContent(/The previous key works until/);
    expect(checkout).not.toHaveTextContent(/previous key/);
  });

  it("says when there are no keys", () => {
    renderPanel([]);

    expect(screen.getByText("No API keys yet.")).toBeInTheDocument();
  });

  it("creates a key with the chosen scopes and shows its secret once", async () => {
    const user = userEvent.setup();
    renderPanel();

    await user.click(screen.getByRole("button", { name: "Create key" }));
    const dialog = screen.getByRole("dialog", { name: "Create an API key" });
    await user.type(within(dialog).getByLabelText("Name"), "Checkout service");
    await user.click(within(dialog).getByRole("checkbox", { name: /Read statistics/ }));
    await user.click(within(dialog).getByRole("checkbox", { name: /Read event schemas/ }));
    await user.click(within(dialog).getByRole("button", { name: "Create key" }));

    expect(actions.createApiKey).toHaveBeenCalledWith("org-1", "Checkout service", ["events:write", "stats:read", "schemas:read"]);
    const shown = await screen.findByRole("dialog", { name: "Copy your new key" });
    expect(within(shown).getByLabelText("Secret key of Checkout service")).toHaveTextContent(SECRET);

    await user.click(within(shown).getByRole("button", { name: "Done" }));
    expect(screen.queryByText(SECRET)).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Create key" }));
    expect(screen.getByRole("dialog", { name: "Create an API key" })).not.toHaveTextContent(SECRET);
  });

  it("asks for a name and a scope before creating", async () => {
    const user = userEvent.setup();
    renderPanel();

    await user.click(screen.getByRole("button", { name: "Create key" }));
    const dialog = screen.getByRole("dialog", { name: "Create an API key" });
    await user.click(within(dialog).getByRole("button", { name: "Create key" }));
    expect(within(dialog).getByLabelText("Name")).toHaveAttribute("aria-invalid", "true");
    expect(dialog).toHaveTextContent("Enter a name of up to 100 characters.");

    await user.type(within(dialog).getByLabelText("Name"), "Export");
    await user.click(within(dialog).getByRole("checkbox", { name: /Send events/ }));
    await user.click(within(dialog).getByRole("button", { name: "Create key" }));
    expect(dialog).toHaveTextContent("Choose at least one scope.");
    expect(actions.createApiKey).not.toHaveBeenCalled();
  });

  it("explains a refusal from the API", async () => {
    actions.createApiKey.mockResolvedValue({ ok: false, error: "apiKeys.conflict" });
    const user = userEvent.setup();
    renderPanel();

    await user.click(screen.getByRole("button", { name: "Create key" }));
    const dialog = screen.getByRole("dialog", { name: "Create an API key" });
    await user.type(within(dialog).getByLabelText("Name"), "One too many");
    await user.click(within(dialog).getByRole("button", { name: "Create key" }));

    expect(await within(dialog).findByRole("alert")).toHaveTextContent("Your organization has 50 API keys.");
  });

  it("rotates a key, stopping the old secret at once if chosen, and shows the new secret", async () => {
    const user = userEvent.setup();
    renderPanel();

    await user.click(screen.getByRole("button", { name: "Rotate Checkout service" }));
    const dialog = screen.getByRole("dialog", { name: "Replace the secret of Checkout service?" });
    await user.click(within(dialog).getByRole("radio", { name: /Stop the old key at once/ }));
    await user.click(within(dialog).getByRole("button", { name: "Replace key" }));

    expect(actions.rotateApiKey).toHaveBeenCalledWith("org-1", "key-1", 0);
    const shown = await screen.findByRole("dialog", { name: "Copy your new key" });
    expect(within(shown).getByLabelText("Secret key of Checkout service")).toHaveTextContent(SECRET);
  });

  it("keeps the old secret for 24 hours by default", async () => {
    const user = userEvent.setup();
    renderPanel();

    await user.click(screen.getByRole("button", { name: "Rotate Reporting job" }));
    await user.click(screen.getByRole("button", { name: "Replace key" }));

    expect(actions.rotateApiKey).toHaveBeenCalledWith("org-1", "key-2", 24);
  });

  it("asks before revoking a key and sends an Idempotency-Key", async () => {
    const user = userEvent.setup();
    renderPanel();

    await user.click(screen.getByRole("button", { name: "Revoke Checkout service" }));
    const dialog = screen.getByRole("dialog", { name: "Revoke Checkout service?" });
    expect(dialog).toHaveTextContent("This cannot be undone.");
    await user.click(within(dialog).getByRole("button", { name: "Revoke key" }));

    expect(actions.revokeApiKey).toHaveBeenCalledWith("org-1", "key-1", expect.any(String));
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("explains a failed revocation and keeps the dialog open", async () => {
    actions.revokeApiKey.mockResolvedValue({ ok: false, error: "apiKeys.forbidden", keepKey: false });
    const user = userEvent.setup();
    renderPanel();

    await user.click(screen.getByRole("button", { name: "Revoke Checkout service" }));
    await user.click(screen.getByRole("button", { name: "Revoke key" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("Only owners and admins can change API keys.");
    expect(screen.getByRole("dialog", { name: "Revoke Checkout service?" })).toBeInTheDocument();
  });
});

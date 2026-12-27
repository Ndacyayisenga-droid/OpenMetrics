import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { SchemaDetail } from "@/components/schemas/SchemaDetail";
import { SchemaEditor } from "@/components/schemas/SchemaEditor";
import { SchemasView } from "@/components/schemas/SchemasView";
import type { EventSchemaVersion } from "@/lib/data/types";
import { emptyProperty, suggestProperties } from "@/lib/schema-draft";

const actions = vi.hoisted(() => ({ saveSchema: vi.fn(), deleteSchema: vi.fn(), setValidationMode: vi.fn() }));
vi.mock("@/lib/data/schema-actions", () => actions);

const navigation = vi.hoisted(() => ({ push: vi.fn() }));
vi.mock("next/navigation", () => ({ useRouter: () => ({ push: navigation.push }) }));

const SITE = "site-1";

const version = (n: number, change: Partial<EventSchemaVersion> = {}): EventSchemaVersion => ({
  eventName: "signup",
  version: n,
  description: "A visitor created an account.",
  properties: [{ path: "plan", type: "string", required: true, allowedValues: ["free", "pro"], description: null }],
  createdAt: `2026-12-2${n}T10:00:00Z`,
  ...change,
});

beforeEach(() => {
  Object.values(actions).forEach((action) => action.mockReset());
  navigation.push.mockReset();
});

describe("SchemaEditor", () => {
  const purchase = suggestProperties([
    { path: "coupon", types: ["string", "integer"], lastSeenAt: "" },
    { path: "seats", types: ["integer", "decimal"], lastSeenAt: "" },
  ]).properties;

  it("shows the suggested properties, points out mixed types, and saves in a few clicks", async () => {
    // GIVEN
    actions.saveSchema.mockResolvedValue({ ok: true, eventName: "purchase", version: 1 });
    render(<SchemaEditor siteId={SITE} existing={null} initial={{ eventName: "purchase", description: "", properties: purchase }} notes={["Suggested."]} />);

    // THEN
    expect(screen.getByText("Suggested.")).toBeInTheDocument();
    expect(screen.getByLabelText("Event name")).toHaveValue("purchase");
    const rows = screen.getAllByRole("group");
    expect(within(rows[0]).getByLabelText("Path")).toHaveValue("coupon");
    expect(within(rows[0]).getByText("Sent with different types: string, integer. Pick the one the schema allows.")).toBeInTheDocument();
    expect(within(rows[1]).getByRole("combobox", { name: "Type" })).toHaveTextContent("decimal");

    // WHEN
    await userEvent.click(within(rows[1]).getByRole("switch", { name: "Required" }));
    await userEvent.click(screen.getByRole("button", { name: "Save schema" }));

    // THEN
    expect(actions.saveSchema).toHaveBeenCalledWith(
      SITE,
      null,
      expect.objectContaining({
        eventName: "purchase",
        properties: [expect.objectContaining({ path: "coupon", type: "string" }), expect.objectContaining({ path: "seats", type: "decimal", required: true })],
      }),
      expect.stringMatching(/^[0-9a-f-]{36}$/),
    );
    await vi.waitFor(() => expect(navigation.push).toHaveBeenCalledWith("/schemas/purchase?site=site-1"));
  });

  it("adds and removes properties and checks them before saving", async () => {
    // GIVEN
    render(<SchemaEditor siteId={SITE} existing={null} initial={{ eventName: "", description: "", properties: [] }} />);

    // WHEN no name
    await userEvent.click(screen.getByRole("button", { name: "Save schema" }));

    // THEN
    expect(screen.getByRole("alert")).toHaveTextContent("Use 1 to 120 letters");
    expect(screen.getByLabelText("Event name")).toHaveAttribute("aria-invalid", "true");

    // WHEN an invalid property
    await userEvent.type(screen.getByLabelText("Event name"), "signup");
    await userEvent.click(screen.getByRole("button", { name: "Add property" }));
    await userEvent.click(screen.getByRole("button", { name: "Add property" }));
    await userEvent.type(within(screen.getAllByRole("group")[0]).getByLabelText("Path"), "plan");
    await userEvent.type(within(screen.getAllByRole("group")[1]).getByLabelText("Path"), "plan");
    await userEvent.click(screen.getByRole("button", { name: "Save schema" }));

    // THEN
    expect(screen.getByRole("alert")).toHaveTextContent("Property 2: Another property has this path.");
    expect(within(screen.getAllByRole("group")[1]).getByLabelText("Path")).toHaveAttribute("aria-invalid", "true");
    expect(actions.saveSchema).not.toHaveBeenCalled();

    // WHEN the second is removed
    await userEvent.click(screen.getAllByRole("button", { name: "Remove plan" })[1]);

    // THEN
    expect(screen.getAllByRole("group")).toHaveLength(1);
  });

  it("disables allowed values for booleans and shows the API's refusal", async () => {
    // GIVEN
    actions.saveSchema.mockResolvedValue({ ok: false, error: "schemas.forbidden", keepKey: false });
    render(
      <SchemaEditor
        siteId={SITE}
        existing="signup"
        initial={{ eventName: "signup", description: "", properties: [{ ...emptyProperty(), path: "trial", type: "boolean" }] }}
      />,
    );

    // THEN
    expect(screen.getByLabelText("Event name")).toHaveAttribute("readonly");
    expect(screen.getByLabelText("Allowed values")).toBeDisabled();

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Save schema" }));

    // THEN
    expect(actions.saveSchema).toHaveBeenCalledWith(SITE, "signup", expect.anything(), expect.any(String));
    await vi.waitFor(() => expect(screen.getByRole("alert")).toHaveTextContent("Only owners and admins can change schemas"));
    expect(navigation.push).not.toHaveBeenCalled();
    expect(screen.getByRole("link", { name: "Cancel" })).toHaveAttribute("href", "/schemas/signup?site=site-1");
  });
});

describe("SchemasView", () => {
  const overview = {
    schemas: [version(2)],
    unschematized: [{ eventName: "purchase", firstSeenAt: "2026-12-14T11:00:00Z", lastSeenAt: "2026-12-31T21:55:43Z", propertyCount: 4 }],
    environments: [
      { name: "production", validationMode: "off" as const },
      { name: "staging", validationMode: "enforce" as const },
    ],
  };

  it("lists the schemas and offers a schema for each event sent without one", () => {
    // WHEN
    render(<SchemasView siteId={SITE} timezone="UTC" {...overview} canManage />);

    // THEN
    expect(screen.getByRole("link", { name: "signup" })).toHaveAttribute("href", "/schemas/signup?site=site-1");
    expect(screen.getByRole("link", { name: "Create schema for purchase" })).toHaveAttribute(
      "href",
      "/schemas/new?site=site-1&event=purchase",
    );
    expect(screen.getByRole("link", { name: "New schema" })).toHaveAttribute("href", "/schemas/new?site=site-1");
    expect(screen.getByRole("combobox", { name: "Validation of staging" })).toHaveTextContent("Enforce: rejected");
  });

  it("shows other members the schemas and validation without the controls to change them", () => {
    // WHEN
    render(<SchemasView siteId={SITE} timezone="UTC" {...overview} canManage={false} />);

    // THEN
    expect(screen.getByText("Only owners and admins of the organization can change schemas and validation.")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "signup" })).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "New schema" })).not.toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "Create schema for purchase" })).not.toBeInTheDocument();
    expect(screen.getByRole("combobox", { name: "Validation of staging" })).toBeDisabled();
  });

  it("says when there are no schemas and nothing left to describe", () => {
    render(<SchemasView siteId={SITE} timezone="UTC" schemas={[]} unschematized={[]} environments={[]} canManage />);
    expect(screen.getByText("No schemas yet")).toBeInTheDocument();
    expect(screen.getByText("Every event your website sent has a schema.")).toBeInTheDocument();
  });

  it("changes an environment's mode, and goes back when that is refused", async () => {
    // GIVEN
    actions.setValidationMode.mockResolvedValueOnce({ ok: true });
    actions.setValidationMode.mockResolvedValueOnce({ ok: false, error: "schemas.forbidden", keepKey: false });
    render(<SchemasView siteId={SITE} timezone="UTC" {...overview} canManage />);
    const production = screen.getByRole("combobox", { name: "Validation of production" });

    // WHEN
    await userEvent.click(production);
    await userEvent.click(await screen.findByRole("option", { name: "Warn: stored and marked" }));

    // THEN
    expect(actions.setValidationMode).toHaveBeenCalledWith(SITE, "production", "warn", expect.any(String));
    expect(await screen.findByText("Validation of production set to Warn: stored and marked.")).toBeInTheDocument();

    // WHEN
    await userEvent.click(production);
    await userEvent.click(await screen.findByRole("option", { name: "Enforce: rejected" }));

    // THEN
    expect(await screen.findByRole("alert")).toHaveTextContent("Only owners and admins");
    expect(production).toHaveTextContent("Warn: stored and marked");
  });
});

describe("SchemaDetail", () => {
  const versions = [version(2, { properties: [], description: null }), version(1)];

  it("shows the version asked for, with its properties, and the list of versions", () => {
    // WHEN
    render(<SchemaDetail siteId={SITE} timezone="UTC" versions={versions} version={1} canManage />);

    // THEN
    expect(screen.getByText("Version 1 of 2")).toBeInTheDocument();
    expect(screen.getByRole("cell", { name: "free, pro" })).toBeInTheDocument();
    const list = within(screen.getByRole("list"));
    expect(list.getByRole("link", { current: "page" })).toHaveAttribute("href", "/schemas/signup?site=site-1&version=1");
    expect(list.getAllByRole("link")[0]).toHaveAttribute("href", "/schemas/signup?site=site-1");
    expect(screen.getByRole("link", { name: "Edit" })).toHaveAttribute("href", "/schemas/signup/edit?site=site-1");
  });

  it("shows other members the schema without editing or deleting it", () => {
    // WHEN
    render(<SchemaDetail siteId={SITE} timezone="UTC" versions={versions} version={1} canManage={false} />);

    // THEN
    expect(screen.getByText("Version 1 of 2")).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: "Edit" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Delete" })).not.toBeInTheDocument();
  });

  it("explains a version without properties or description", () => {
    render(<SchemaDetail siteId={SITE} timezone="UTC" versions={versions} version={2} canManage />);
    expect(screen.getByText("No description.")).toBeInTheDocument();
    expect(screen.getByText(/This schema has no properties/)).toBeInTheDocument();
  });

  it("deletes the schema after asking", async () => {
    // GIVEN
    actions.deleteSchema.mockResolvedValueOnce({ ok: false, error: "schemas.deleteFailed", keepKey: true });
    actions.deleteSchema.mockResolvedValueOnce({ ok: true, eventName: "signup", version: 0 });
    render(<SchemaDetail siteId={SITE} timezone="UTC" versions={versions} version={2} canManage />);

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Delete" }));
    const dialog = await screen.findByRole("dialog", { name: "Delete the signup schema?" });
    await userEvent.click(within(dialog).getByRole("button", { name: "Delete" }));

    // THEN
    expect(await within(dialog).findByRole("alert")).toHaveTextContent("could not be deleted");

    // WHEN
    await userEvent.click(within(dialog).getByRole("button", { name: "Delete" }));

    // THEN
    await vi.waitFor(() => expect(navigation.push).toHaveBeenCalledWith("/schemas?site=site-1"));
    const keys = actions.deleteSchema.mock.calls.map((call) => call[2]);
    expect(keys[0]).toBe(keys[1]);
  });
});

import type { Schemas } from "@openmetrics/api-client";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { AuditLogSettings } from "@/components/settings/audit/AuditLogSettings";

const loadAuditRecords = vi.hoisted(() => vi.fn());
vi.mock("@/lib/data/audit-actions", () => ({ loadAuditRecords }));

const record = (overrides: Partial<Schemas["AuditRecord"]>): Schemas["AuditRecord"] => ({
  id: crypto.randomUUID(),
  occurred_at: "2026-12-20T10:15:00Z",
  actor: { type: "user", id: "u1", name: "Ada Lovelace" },
  action: "site.retention_changed",
  target: { type: "site", id: "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01" },
  details: { from: "24", to: "6" },
  request_id: null,
  ...overrides,
});

beforeEach(() => loadAuditRecords.mockReset());

describe("AuditLogSettings", () => {
  it("tells viewers that only owners and admins read the audit log", () => {
    render(<AuditLogSettings organizationId="o1" initial={null} canRead={false} />);

    expect(screen.getByText("Only owners and admins of the organization can read the audit log.")).toBeInTheDocument();
    expect(screen.queryByRole("table")).not.toBeInTheDocument();
  });

  it("shows each record's time, actor, action in words, target and details", () => {
    render(
      <AuditLogSettings
        organizationId="o1"
        canRead
        initial={{
          data: [
            record({}),
            record({ actor: { type: "system", id: null, name: null }, action: "export.succeeded", details: {} }),
            record({ actor: { type: "user", id: "u2", name: null }, action: "something.new" }),
          ],
          next_cursor: null,
        }}
      />,
    );

    const rows = within(screen.getByRole("table", { name: "Audit records, newest first" })).getAllByRole("row");
    expect(rows[1]).toHaveTextContent("Dec 20, 10:15:00 UTC");
    expect(rows[1]).toHaveTextContent("Ada Lovelace");
    expect(rows[1]).toHaveTextContent("Changed the retention period");
    expect(rows[1]).toHaveTextContent("0193b9f0");
    expect(within(rows[1]).getByText("to").nextSibling).toHaveTextContent("6");
    expect(rows[2]).toHaveTextContent("Open Metrics (automatic)");
    expect(rows[2]).toHaveTextContent("Export ready");
    // An action without a label shows as itself, and a deleted account as such.
    expect(rows[3]).toHaveTextContent("Deleted account");
    expect(within(rows[3]).getAllByText("something.new")).toHaveLength(2);
    expect(screen.queryByRole("button", { name: "Show more" })).not.toBeInTheDocument();
  });

  it("filters by a group of actions and UTC dates, then shows more records with the cursor", async () => {
    // GIVEN
    loadAuditRecords
      .mockResolvedValueOnce({ ok: true, page: { data: [record({ action: "export.requested" })], next_cursor: "c1" } })
      .mockResolvedValueOnce({ ok: true, page: { data: [record({ action: "export.cancelled" })], next_cursor: null } });
    render(<AuditLogSettings organizationId="o1" canRead initial={{ data: [record({})], next_cursor: null }} />);
    const form = screen.getByRole("form", { name: "Filter the audit log" });

    // WHEN
    await userEvent.selectOptions(within(form).getByLabelText("Actions"), "export");
    await userEvent.type(within(form).getByLabelText("From (UTC)"), "2026-12-01");
    await userEvent.type(within(form).getByLabelText("To (UTC)"), "2026-12-20");
    await userEvent.click(within(form).getByRole("button", { name: "Show records" }));

    // THEN
    const filter = { group: "export", from: "2026-12-01", to: "2026-12-20" };
    expect(loadAuditRecords).toHaveBeenLastCalledWith("o1", filter);
    expect(await screen.findByText("Requested an export")).toBeInTheDocument();
    expect(screen.queryByText("Changed the retention period")).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Show more" }));
    expect(loadAuditRecords).toHaveBeenLastCalledWith("o1", filter, "c1");
    expect(await screen.findByText("Cancelled an export")).toBeInTheDocument();
    expect(screen.getByText("Requested an export")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Show more" })).not.toBeInTheDocument();
  });

  it("keeps the records shown and says why when a page cannot be loaded", async () => {
    // GIVEN
    loadAuditRecords.mockResolvedValue({ ok: false, error: "auditLog.loadFailed" });
    render(<AuditLogSettings organizationId="o1" canRead initial={{ data: [record({})], next_cursor: "c1" }} />);

    // WHEN
    await userEvent.click(screen.getByRole("button", { name: "Show more" }));

    // THEN
    expect(await screen.findByRole("alert")).toHaveTextContent("The audit log could not be loaded. Try again.");
    expect(screen.getByText("Changed the retention period")).toBeInTheDocument();
  });

  it("does not send a reversed date range", async () => {
    render(<AuditLogSettings organizationId="o1" canRead initial={{ data: [], next_cursor: null }} />);
    const form = screen.getByRole("form", { name: "Filter the audit log" });

    await userEvent.type(within(form).getByLabelText("From (UTC)"), "2026-12-20");
    await userEvent.type(within(form).getByLabelText("To (UTC)"), "2026-12-01");

    expect(within(form).getByRole("button", { name: "Show records" })).toBeDisabled();
    expect(within(form).getByText("The end date must be on or after the start date.")).toBeInTheDocument();
    expect(screen.getByText("No records match.")).toBeInTheDocument();
  });
});

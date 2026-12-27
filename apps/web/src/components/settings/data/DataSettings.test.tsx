import type { Schemas } from "@openmetrics/api-client";
import { act, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { DataSettings } from "@/components/settings/data/DataSettings";
import { REFRESH_MS } from "@/components/settings/data/shared";
import type { DataManagement } from "@/lib/data/data-management";

const actions = vi.hoisted(() => ({
  requestExport: vi.fn(),
  cancelExport: vi.fn(),
  scheduleExport: vi.fn(),
  deleteExportSchedule: vi.fn(),
  createImport: vi.fn(),
  startImport: vi.fn(),
  cancelImport: vi.fn(),
  requestDeletion: vi.fn(),
}));
vi.mock("@/lib/data/data-actions", () => actions);

const refresh = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh }) }));

const exportItem = (status: Schemas["Export"]["status"]): Schemas["Export"] => ({
  id: `export-${status}`,
  site_id: "s1",
  dataset: "events",
  format: "csv",
  environment: null,
  from: "2026-12-01",
  to: "2026-12-07",
  status,
  error: null,
  rows: status === "succeeded" ? 1200 : null,
  size_bytes: status === "succeeded" ? 1_500_000 : null,
  requested_at: "2026-12-08T09:00:00Z",
  finished_at: null,
  expires_at: null,
  download_url: status === "succeeded" ? "https://storage.example.com/file.csv" : null,
  download_expires_at: status === "succeeded" ? "2026-12-09T09:00:00Z" : null,
  schedule_id: null,
});

const importItem: Schemas["Import"] = {
  id: "import-1",
  site_id: "s1",
  source: "csv",
  environment: "production",
  file_name: "history.csv",
  size_bytes: 2048,
  status: "queued",
  error: null,
  error_detail: null,
  rows: null,
  imported_rows: null,
  row_errors: [],
  row_error_count: 0,
  first_date: null,
  last_date: null,
  upload_url: null,
  upload_expires_at: null,
  created_at: "2026-12-08T09:00:00Z",
  finished_at: null,
};

const deletion: Schemas["DeletionRequest"] = {
  id: "d1",
  scope: "data",
  site_id: "s1",
  criteria: { environment: "staging" },
  status: "requested",
  requested_at: "2026-12-08T09:00:00Z",
  delete_by: "2026-12-15T09:00:00Z",
  completed_at: null,
};

function data(overrides: Partial<DataManagement> = {}): DataManagement {
  return {
    siteId: "s1",
    today: "2026-12-27",
    environments: ["production", "staging"],
    exports: [exportItem("succeeded")],
    schedules: [
      {
        id: "sched-1",
        site_id: "s1",
        dataset: "sessions",
        format: "parquet",
        environment: "staging",
        frequency: "weekly",
        next_run_at: "2026-12-28T01:00:00Z",
        last_export_id: null,
        created_at: "2026-12-01T09:00:00Z",
      },
    ],
    imports: [importItem],
    deletions: [deletion],
    ...overrides,
  };
}

beforeEach(() => {
  Object.values(actions).forEach((action) => action.mockReset());
  refresh.mockReset();
});

afterEach(() => vi.useRealTimers());

describe("DataSettings", () => {
  it("lets owners and admins start every data action", () => {
    render(<DataSettings data={data()} siteName="Shop" canManage />);

    expect(screen.getByRole("form", { name: "New export" })).toBeInTheDocument();
    expect(screen.getByRole("form", { name: "New scheduled export" })).toBeInTheDocument();
    expect(screen.getByRole("form", { name: "New import" })).toBeInTheDocument();
    expect(screen.getByRole("form", { name: "New deletion" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /Delete file/ })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /^Stop/ })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /^Cancel history\.csv/ })).toBeInTheDocument();
  });

  it("shows viewers every list, with the download link, but no way to start, cancel or delete", () => {
    render(<DataSettings data={data()} siteName="Shop" canManage={false} />);

    expect(screen.getByText("Only owners and admins of the organization can export, import or delete data.")).toBeInTheDocument();
    expect(screen.queryByRole("form")).not.toBeInTheDocument();
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Download/ })).toHaveAttribute("href", "https://storage.example.com/file.csv");
    expect(screen.getByText("1,200 rows, 1.5 MB")).toBeInTheDocument();
    expect(screen.getByText("history.csv")).toBeInTheDocument();
    expect(screen.getByText("Deletes events of the staging environment.")).toBeInTheDocument();
    expect(screen.getByText("Deleted from live systems by Dec 15, 09:00:00 UTC")).toBeInTheDocument();
  });

  it("says which list could not be loaded", () => {
    render(<DataSettings data={data({ exports: null, deletions: null })} siteName="Shop" canManage />);

    expect(screen.getByText("The exports could not be loaded. Reload the page to try again.")).toBeInTheDocument();
    expect(screen.getByText("The deletions could not be loaded. Reload the page to try again.")).toBeInTheDocument();
    expect(within(screen.getByRole("list", { name: "Imports" })).getByText("history.csv", { selector: "p" })).toBeInTheDocument();
  });

  it("reloads the lists while an export or import is open, and stops once none is", () => {
    // GIVEN
    vi.useFakeTimers();
    const { rerender } = render(<DataSettings data={data({ exports: [exportItem("running")] })} siteName="Shop" canManage />);

    // WHEN
    act(() => vi.advanceTimersByTime(REFRESH_MS * 2));

    // THEN
    expect(refresh).toHaveBeenCalledTimes(2);
    rerender(
      <DataSettings
        data={data({ exports: [exportItem("succeeded")], imports: [{ ...importItem, status: "succeeded" }] })}
        siteName="Shop"
        canManage
      />,
    );
    act(() => vi.advanceTimersByTime(REFRESH_MS * 3));
    expect(refresh).toHaveBeenCalledTimes(2);
  });

  it("asks before deleting, with a summary of exactly what is deleted, then sends those criteria", async () => {
    // GIVEN
    actions.requestDeletion.mockResolvedValue({ ok: true });
    render(<DataSettings data={data({ deletions: [] })} siteName="Shop" canManage />);
    const form = screen.getByRole("form", { name: "New deletion" });

    // WHEN
    await userEvent.selectOptions(within(form).getByLabelText("Environment"), "production");
    await userEvent.type(within(form).getByLabelText("Event name (optional)"), "signup");
    await userEvent.type(within(form).getByLabelText("Property (optional)"), "plan");
    await userEvent.type(within(form).getByLabelText("Property value"), "pro");
    await userEvent.click(within(form).getByRole("button", { name: "Delete events…" }));

    // THEN
    const summary = 'Deletes events of the production environment, named signup, whose property plan is "pro".';
    const dialog = await screen.findByRole("dialog", { name: "Delete these events?" });
    expect(within(dialog).getByText(summary)).toBeInTheDocument();
    expect(actions.requestDeletion).not.toHaveBeenCalled();
    await userEvent.click(within(dialog).getByRole("button", { name: "Delete events" }));
    expect(actions.requestDeletion).toHaveBeenCalledWith(
      "s1",
      { environment: "production", event_name: "signup", property: { path: "plan", value: "pro" } },
      expect.stringMatching(/^[0-9a-f-]{36}$/),
    );
    expect(await screen.findByText("Deletion requested. Its progress appears below.")).toBeInTheDocument();
  });

  it("refuses a deletion without criteria or with a property but no value", async () => {
    // GIVEN
    render(<DataSettings data={data()} siteName="Shop" canManage />);
    const form = screen.getByRole("form", { name: "New deletion" });

    // WHEN
    await userEvent.click(within(form).getByRole("button", { name: "Delete events…" }));

    // THEN
    expect(within(form).getByRole("alert")).toHaveTextContent("Choose at least one criterion.");
    await userEvent.type(within(form).getByLabelText("Property (optional)"), "plan");
    expect(within(form).getByRole("alert")).toHaveTextContent("Give the property value whose events are deleted.");
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it("queues an export of the chosen range, and explains a refusal", async () => {
    // GIVEN
    actions.requestExport.mockResolvedValueOnce({ ok: false, error: "dataExports.conflict", keepKey: false });
    actions.requestExport.mockResolvedValueOnce({ ok: true });
    render(<DataSettings data={data()} siteName="Shop" canManage />);
    const form = screen.getByRole("form", { name: "New export" });
    await userEvent.selectOptions(within(form).getByLabelText("Format"), "parquet");
    await userEvent.selectOptions(within(form).getByLabelText("Environment"), "staging");

    // WHEN
    await userEvent.click(within(form).getByRole("button", { name: "Export" }));

    // THEN
    expect(await within(form).findByRole("status")).toHaveTextContent(/already has two exports in progress/);
    await userEvent.click(within(form).getByRole("button", { name: "Export" }));
    expect(await within(form).findByText(/Export queued/)).toBeInTheDocument();
    expect(actions.requestExport).toHaveBeenLastCalledWith(
      "s1",
      { dataset: "events", format: "parquet", environment: "staging", from: "2026-11-28", to: "2026-12-27" },
      expect.any(String),
    );
    // A refusal stored with the key needs a new key for the next attempt.
    expect(actions.requestExport.mock.calls[0][2]).not.toBe(actions.requestExport.mock.calls[1][2]);
  });

  it("previews a CSV file and blocks the upload when a required column is missing", async () => {
    // GIVEN
    render(<DataSettings data={data()} siteName="Shop" canManage />);
    const form = screen.getByRole("form", { name: "New import" });
    const file = new File(["timestamp,name\n2026-12-01T10:00:00Z,pageview\n"], "history.csv", { type: "text/csv" });

    // WHEN
    await userEvent.upload(within(form).getByLabelText("File"), file);

    // THEN
    expect(await within(form).findByText("Missing required columns: visitor_id.")).toBeInTheDocument();
    expect(within(form).getByRole("table", { name: /first rows of the file/ })).toBeInTheDocument();
    expect(within(form).getByRole("button", { name: "Upload and import" })).toBeDisabled();
    expect(actions.createImport).not.toHaveBeenCalled();
  });
});

import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { Schemas } from "@openmetrics/api-client";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { CustomReports } from "@/components/reports/CustomReports";

const refresh = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({ useRouter: () => ({ refresh }) }));

const actions = vi.hoisted(() => ({ saveReport: vi.fn(), deleteReport: vi.fn(), previewReport: vi.fn() }));
vi.mock("@/lib/data/report-actions", () => actions);

const RANGE = { preset: "30d" as const, from: "2026-11-28", to: "2026-12-27", timezone: "Europe/Berlin", days: 30 };

const BREAKDOWN: Schemas["ReportResults"] = {
  definition: { type: "breakdown", dimension: "page", metrics: ["visitors"], range: { preset: "30d" }, chart: "bar" },
  breakdown: {
    site_id: "site-1",
    environment: "production",
    range: RANGE,
    dimension: "page",
    rows: [
      { value: "/pricing", visitors: 40, pageviews: 90 },
      { value: "/docs", visitors: 25, pageviews: 30 },
    ],
    next_cursor: null,
  },
};

const TOTALS: Schemas["ReportResults"] = {
  definition: { type: "totals", metrics: ["visitors"], range: { preset: "30d" }, chart: "number" },
  aggregate: { site_id: "site-1", environment: "production", range: RANGE, results: { visitors: { value: 1234 }, visits: { value: 1500 } } },
};

const report = (id: string, name: string, editable = true): Schemas["Report"] => ({
  id,
  name,
  definition: {
    type: "breakdown",
    dimension: "country",
    metrics: ["visitors", "pageviews"],
    filters: ["page:contains:/docs"],
    range: { preset: "7d" },
    environment: "production",
    limit: 5,
    chart: "table",
  },
  editable,
  created_at: "2026-12-27T10:00:00Z",
  updated_at: "2026-12-27T10:00:00Z",
});

describe("CustomReports", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    actions.previewReport.mockResolvedValue({ ok: true, results: BREAKDOWN });
  });

  it("previews the new report as it is built, and again after each change", async () => {
    // GIVEN
    const user = userEvent.setup();
    render(<CustomReports siteId="site-1" reports={[]} />);

    // THEN the default definition: top pages by visitors and pageviews over 30 days, as bars
    expect(await screen.findByRole("table", { name: "Preview" }, { timeout: 2000 })).toBeInTheDocument();
    expect(actions.previewReport).toHaveBeenLastCalledWith("site-1", {
      type: "breakdown",
      dimension: "page",
      limit: 10,
      metrics: ["visitors", "pageviews"],
      filters: [],
      range: { preset: "30d" },
      chart: "bar",
    });

    // WHEN totals of visitors and visits, as numbers
    actions.previewReport.mockResolvedValue({ ok: true, results: TOTALS });
    await user.click(screen.getByRole("radio", { name: "Totals" }));

    // THEN the old preview gives way until the new one arrives
    expect(screen.queryByRole("table", { name: "Preview" })).not.toBeInTheDocument();
    expect(screen.getByText("Updating the preview…")).toBeInTheDocument();

    // WHEN
    await user.click(screen.getByRole("checkbox", { name: "Visits" }));
    await user.click(screen.getByRole("radio", { name: "Numbers" }));

    // THEN
    expect(await screen.findByText("1,234", undefined, { timeout: 2000 })).toBeInTheDocument();
    await waitFor(() =>
      expect(actions.previewReport).toHaveBeenLastCalledWith(
        "site-1",
        expect.objectContaining({ type: "totals", metrics: ["visitors", "pageviews", "visits"], chart: "number" }),
      ),
    );
    expect(actions.previewReport.mock.lastCall?.[1]).not.toHaveProperty("dimension");
  });

  it("offers only the metrics and charts of the chosen type, and keeps the last metric", async () => {
    // GIVEN
    const user = userEvent.setup();
    render(<CustomReports siteId="site-1" reports={[]} />);

    // WHEN
    await user.click(screen.getByRole("checkbox", { name: "Pageviews" }));

    // THEN
    const metrics = within(screen.getByRole("group", { name: "Metrics" }));
    expect(metrics.getAllByRole("checkbox").map((box) => box.getAttribute("aria-checked") ?? (box as HTMLInputElement).checked)).toEqual([true, false]);
    expect(metrics.getByRole("checkbox", { name: "Visitors" })).toBeDisabled();
    expect(within(screen.getByRole("group", { name: "Chart" })).getAllByRole("radio").map((radio) => radio.getAttribute("value"))).toEqual(["bar", "table"]);
    expect(screen.queryByRole("checkbox", { name: "Bounce rate" })).not.toBeInTheDocument();
  });

  it("explains instead of previewing hours over 30 days or an unfinished filter", async () => {
    // GIVEN
    const user = userEvent.setup();
    render(<CustomReports siteId="site-1" reports={[]} />);
    await screen.findByRole("table", { name: "Preview" }, { timeout: 2000 });
    actions.previewReport.mockClear();

    // WHEN
    await user.click(screen.getByRole("radio", { name: "Over time" }));
    await user.click(screen.getByRole("radio", { name: "Per hour" }));

    // THEN
    expect(screen.getAllByText("Per hour needs a range of at most 7 days.").length).toBeGreaterThan(0);

    // WHEN
    await user.click(screen.getByRole("radio", { name: "Per day" }));
    await user.click(screen.getByRole("button", { name: "Add report filter" }));

    // THEN
    expect(screen.getByText("Enter a value for every filter, or remove it.")).toBeInTheDocument();
    await new Promise((resolve) => setTimeout(resolve, 500));
    expect(actions.previewReport).not.toHaveBeenCalledWith("site-1", expect.objectContaining({ interval: "hour" }));
  });

  it("saves a new report with its name and filters", async () => {
    // GIVEN
    const user = userEvent.setup();
    actions.saveReport.mockResolvedValue({ ok: true, report: report("r-new", "Docs pages") });
    render(<CustomReports siteId="site-1" reports={[]} />);

    // WHEN
    await user.click(screen.getByRole("button", { name: "Add report filter" }));
    await user.selectOptions(screen.getByRole("combobox", { name: "Condition of filter 1" }), "contains");
    await user.type(screen.getByRole("textbox", { name: "Value of filter 1" }), "/docs");
    await user.type(screen.getByRole("textbox", { name: "Report name" }), "Docs pages");
    await user.click(screen.getByRole("button", { name: "Save report" }));

    // THEN
    expect(await screen.findByText("Saved “Docs pages”.")).toBeInTheDocument();
    expect(actions.saveReport).toHaveBeenCalledWith(
      "site-1",
      null,
      "Docs pages",
      expect.objectContaining({ filters: ["page:contains:/docs"] }),
      expect.any(String),
    );
    expect(refresh).toHaveBeenCalled();
  });

  it("asks for a name before saving", async () => {
    // GIVEN
    const user = userEvent.setup();
    render(<CustomReports siteId="site-1" reports={[]} />);

    // WHEN
    await user.click(screen.getByRole("button", { name: "Save report" }));

    // THEN
    expect(screen.getByText("Enter a name for the report.")).toBeInTheDocument();
    expect(screen.getByRole("textbox", { name: "Report name" })).toHaveAttribute("aria-invalid", "true");
    expect(actions.saveReport).not.toHaveBeenCalled();
  });

  it("opens a saved report, renames it and saves a copy", async () => {
    // GIVEN
    const user = userEvent.setup();
    actions.saveReport.mockResolvedValue({ ok: true, report: report("r-1", "Countries") });
    render(<CustomReports siteId="site-1" reports={[report("r-1", "Countries")]} />);

    // WHEN
    await user.click(screen.getByRole("button", { name: /Countries/ }));

    // THEN the definition is in the form
    expect(screen.getByRole("radio", { name: "Top values" })).toBeChecked();
    expect(screen.getByRole("combobox", { name: "Group by" })).toHaveValue("country");
    expect(screen.getByRole("spinbutton", { name: "Rows" })).toHaveValue(5);
    expect(screen.getByRole("textbox", { name: "Value of filter 1" })).toHaveValue("/docs");
    expect(screen.getByRole("radio", { name: "Table" })).toBeChecked();

    // WHEN renamed
    const name = screen.getByRole("textbox", { name: "Report name" });
    await user.clear(name);
    await user.type(name, "Countries of docs readers");
    await user.click(screen.getByRole("button", { name: "Save changes" }));

    // THEN
    await waitFor(() =>
      expect(actions.saveReport).toHaveBeenCalledWith("site-1", "r-1", "Countries of docs readers", expect.anything(), expect.any(String)),
    );

    // WHEN copied
    await user.click(screen.getByRole("button", { name: "Save as a copy" }));

    // THEN
    await waitFor(() =>
      expect(actions.saveReport).toHaveBeenLastCalledWith("site-1", null, "Countries (copy)", expect.anything(), expect.any(String)),
    );
  });

  it("deletes a report after asking", async () => {
    // GIVEN
    const user = userEvent.setup();
    actions.deleteReport.mockResolvedValue({ ok: true, report: null });
    render(<CustomReports siteId="site-1" reports={[report("r-1", "Countries")]} />);
    await user.click(screen.getByRole("button", { name: /Countries/ }));

    // WHEN
    await user.click(screen.getByRole("button", { name: "Delete" }));
    const dialog = await screen.findByRole("dialog", { name: "Delete this report?" });
    await user.click(within(dialog).getByRole("button", { name: "Delete report" }));

    // THEN
    expect(await screen.findByText("Deleted “Countries”.")).toBeInTheDocument();
    expect(actions.deleteReport).toHaveBeenCalledWith("site-1", "r-1", expect.any(String));
    expect(screen.getByRole("textbox", { name: "Report name" })).toHaveValue("");
  });

  it("lets members copy but not change a report someone else saved", async () => {
    // GIVEN
    const user = userEvent.setup();
    actions.saveReport.mockResolvedValue({ ok: true, report: report("r-2", "Theirs") });
    render(<CustomReports siteId="site-1" reports={[report("r-1", "Theirs", false)]} />);

    // WHEN
    await user.click(screen.getByRole("button", { name: /Theirs/ }));

    // THEN
    expect(screen.getByText(/Someone else saved this report/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Delete" })).not.toBeInTheDocument();

    // WHEN saved
    await user.click(screen.getByRole("button", { name: "Save report" }));

    // THEN as a new report
    await waitFor(() => expect(actions.saveReport).toHaveBeenCalledWith("site-1", null, "Theirs", expect.anything(), expect.any(String)));
  });

  it("shows why a save or preview failed", async () => {
    // GIVEN
    const user = userEvent.setup();
    actions.previewReport.mockResolvedValue({ ok: false, error: "customReports.tooExpensive" });
    actions.saveReport.mockResolvedValue({ ok: false, error: "customReports.conflict", nameField: true, keepKey: false });
    render(<CustomReports siteId="site-1" reports={[]} />);

    // THEN
    expect(await screen.findByRole("alert", undefined, { timeout: 2000 })).toHaveTextContent("would read too much data");

    // WHEN
    await user.type(screen.getByRole("textbox", { name: "Report name" }), "Taken");
    await user.click(screen.getByRole("button", { name: "Save report" }));

    // THEN
    expect(await screen.findByText(/already has a report with this name/)).toBeInTheDocument();
    expect(screen.getByRole("textbox", { name: "Report name" })).toHaveAttribute("aria-invalid", "true");
  });

  it("asks for a website without one", () => {
    render(<CustomReports reports={[]} />);

    expect(screen.getByText("Add a website first")).toBeInTheDocument();
    expect(actions.previewReport).not.toHaveBeenCalled();
  });
});

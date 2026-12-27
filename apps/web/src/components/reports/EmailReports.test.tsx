import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { Schemas } from "@openmetrics/api-client";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { EmailReports, parseRecipients } from "@/components/reports/EmailReports";

const actions = vi.hoisted(() => ({ saveReportSchedule: vi.fn(), deleteReportSchedule: vi.fn() }));
vi.mock("@/lib/data/report-schedule-actions", () => actions);

const schedule = (id: string, overrides: Partial<Schemas["ReportSchedule"]> = {}): Schemas["ReportSchedule"] => ({
  id,
  site_id: "site-1",
  standard_report: "overview",
  report_id: null,
  report_name: "Overview",
  frequency: "weekly",
  recipients: [
    { email: "ana@example.com", status: "active" },
    { email: "partner@example.org", status: "pending" },
    { email: "gone@example.org", status: "unsubscribed" },
  ],
  next_run_at: "2027-01-04T05:00:00Z",
  last_sent_at: null,
  created_at: "2026-12-28T09:00:00Z",
  updated_at: "2026-12-28T09:00:00Z",
  ...overrides,
});

const custom: Schemas["Report"] = {
  id: "report-1",
  name: "Visitors by country",
  definition: { type: "breakdown", dimension: "country", metrics: ["visitors"], range: { preset: "30d" }, chart: "bar" },
  editable: true,
  created_at: "2026-12-27T10:00:00Z",
  updated_at: "2026-12-27T10:00:00Z",
};

const form = () => screen.getByRole("form", { name: "New email report" });

describe("parseRecipients", () => {
  it("splits on commas, semicolons, spaces and new lines and drops repeats, case ignored", () => {
    expect(parseRecipients(" ana@example.com,\nBen@example.org; ben@example.org  cy@example.net ")).toEqual({
      ok: true,
      emails: ["ana@example.com", "Ben@example.org", "cy@example.net"],
    });
  });

  it("refuses no address, a malformed one and more than 10", () => {
    expect(parseRecipients(" \n ")).toEqual({ ok: false, error: "reportSchedules.recipientsRequired" });
    expect(parseRecipients("ana@example.com, Ana <ana@example.com>")).toEqual({
      ok: false,
      error: "reportSchedules.recipientsInvalid",
    });
    expect(parseRecipients("ana@example")).toEqual({ ok: false, error: "reportSchedules.recipientsInvalid" });
    const eleven = Array.from({ length: 11 }, (_, i) => `p${i}@example.com`).join(",");
    expect(parseRecipients(eleven)).toEqual({ ok: false, error: "reportSchedules.recipientsTooMany" });
  });
});

describe("Reports → Email reports", () => {
  beforeEach(() => {
    actions.saveReportSchedule.mockReset().mockResolvedValue({ ok: true });
    actions.deleteReportSchedule.mockReset().mockResolvedValue({ ok: true });
  });

  it("lists each schedule with its next email and every recipient's status", () => {
    // GIVEN
    render(
      <EmailReports
        siteId="site-1"
        reports={[custom]}
        schedules={[
          schedule("s-1"),
          schedule("s-2", {
            standard_report: null,
            report_id: "report-1",
            report_name: "Visitors by country",
            frequency: "monthly",
            recipients: [{ email: "ana@example.com", status: "active" }],
            last_sent_at: "2026-12-01T05:00:12Z",
          }),
        ]}
      />,
    );

    // THEN
    const list = screen.getByRole("list", { name: "Scheduled email reports" });
    const rows = within(list).getAllByRole("listitem").filter((item) => item.parentElement === list);
    expect(rows).toHaveLength(2);
    expect(within(rows[0]).getByText("Overview, Weekly", { selector: "p" })).toBeInTheDocument();
    expect(within(rows[0]).getByText(/Next email/)).toBeInTheDocument();
    const recipients = within(rows[0]).getByRole("list", { name: "Recipients of Overview, Weekly" });
    expect(within(recipients).getByText("partner@example.org").nextSibling).toHaveTextContent("Awaiting confirmation");
    expect(within(recipients).getByText("ana@example.com").nextSibling).toHaveTextContent("Active");
    expect(within(recipients).getByText("gone@example.org").nextSibling).toHaveTextContent("Unsubscribed");
    expect(within(rows[1]).getByText("Visitors by country, Monthly", { selector: "p" })).toBeInTheDocument();
    expect(within(rows[1]).getByText(/last sent/)).toBeInTheDocument();
  });

  it("schedules a standard report for the addresses entered", async () => {
    // GIVEN
    const user = userEvent.setup();
    render(<EmailReports siteId="site-1" reports={[custom]} schedules={[]} />);
    expect(screen.getByText("No reports are emailed yet.")).toBeInTheDocument();

    // WHEN
    await user.selectOptions(within(form()).getByLabelText("Report"), "Engagement");
    await user.selectOptions(within(form()).getByLabelText("Frequency"), "Daily");
    await user.type(within(form()).getByLabelText("Recipients"), "ana@example.com, partner@example.org");
    await user.click(within(form()).getByRole("button", { name: "Schedule report" }));

    // THEN
    await waitFor(() => expect(within(form()).getByRole("status")).toHaveTextContent(/Scheduled/));
    expect(actions.saveReportSchedule).toHaveBeenCalledWith(
      "site-1",
      null,
      { standard_report: "engagement", report_id: null, frequency: "daily", recipients: ["ana@example.com", "partner@example.org"] },
      expect.any(String),
    );
    expect(within(form()).getByLabelText("Recipients")).toHaveValue("");
  });

  it("schedules a custom report", async () => {
    // GIVEN
    const user = userEvent.setup();
    render(<EmailReports siteId="site-1" reports={[custom]} schedules={[]} />);

    // WHEN
    await user.selectOptions(within(form()).getByLabelText("Report"), "Visitors by country");
    await user.type(within(form()).getByLabelText("Recipients"), "ana@example.com");
    await user.click(within(form()).getByRole("button", { name: "Schedule report" }));

    // THEN
    await waitFor(() => expect(actions.saveReportSchedule).toHaveBeenCalled());
    expect(actions.saveReportSchedule.mock.calls[0][2]).toEqual({
      standard_report: null,
      report_id: "report-1",
      frequency: "weekly",
      recipients: ["ana@example.com"],
    });
  });

  it("marks the recipients and sends nothing when an address is malformed", async () => {
    // GIVEN
    const user = userEvent.setup();
    render(<EmailReports siteId="site-1" reports={[]} schedules={[]} />);

    // WHEN
    await user.type(within(form()).getByLabelText("Recipients"), "ana at example.com");
    await user.click(within(form()).getByRole("button", { name: "Schedule report" }));

    // THEN
    expect(within(form()).getByLabelText("Recipients")).toHaveAttribute("aria-invalid", "true");
    expect(within(form()).getByRole("status")).toHaveTextContent("Enter each recipient as an email address");
    expect(actions.saveReportSchedule).not.toHaveBeenCalled();
  });

  it("shows the backend's reason, and marks the recipients when they are the problem", async () => {
    // GIVEN
    actions.saveReportSchedule.mockResolvedValue({
      ok: false,
      error: "reportSchedules.recipientsInvalid",
      recipientsField: true,
      keepKey: false,
    });
    const user = userEvent.setup();
    render(<EmailReports siteId="site-1" reports={[]} schedules={[]} />);

    // WHEN
    await user.type(within(form()).getByLabelText("Recipients"), "ana@example.com");
    await user.click(within(form()).getByRole("button", { name: "Schedule report" }));

    // THEN
    await waitFor(() => expect(within(form()).getByLabelText("Recipients")).toHaveAttribute("aria-invalid", "true"));
    expect(within(form()).getByRole("status")).toHaveTextContent("Enter each recipient as an email address");
  });

  it("changes a schedule in place, starting from its report, frequency and recipients", async () => {
    // GIVEN
    const user = userEvent.setup();
    render(<EmailReports siteId="site-1" reports={[custom]} schedules={[schedule("s-1")]} />);

    // WHEN
    await user.click(screen.getByRole("button", { name: "Edit Overview, Weekly" }));
    const edit = screen.getByRole("form", { name: "Change email report" });
    expect(within(edit).getByLabelText("Report")).toHaveValue("standard:overview");
    expect(within(edit).getByLabelText("Recipients")).toHaveValue(
      "ana@example.com\npartner@example.org\ngone@example.org",
    );
    await user.selectOptions(within(edit).getByLabelText("Frequency"), "Monthly");
    await user.click(within(edit).getByRole("button", { name: "Save changes" }));

    // THEN
    await waitFor(() => expect(screen.getByRole("form", { name: "New email report" })).toBeInTheDocument());
    expect(actions.saveReportSchedule).toHaveBeenCalledWith(
      "site-1",
      "s-1",
      {
        standard_report: "overview",
        report_id: null,
        frequency: "monthly",
        recipients: ["ana@example.com", "partner@example.org", "gone@example.org"],
      },
      expect.any(String),
    );
  });

  it("deletes a schedule, and says so when it can't", async () => {
    // GIVEN
    actions.deleteReportSchedule.mockResolvedValue({ ok: false, error: "reportSchedules.deleteFailed", keepKey: true });
    const user = userEvent.setup();
    render(<EmailReports siteId="site-1" reports={[]} schedules={[schedule("s-1")]} />);

    // WHEN
    await user.click(screen.getByRole("button", { name: "Delete Overview, Weekly" }));

    // THEN
    expect(actions.deleteReportSchedule).toHaveBeenCalledWith("site-1", "s-1", expect.any(String));
    expect(await screen.findByRole("alert")).toHaveTextContent("couldn’t be deleted");
  });

  it("offers no new schedule at the limit, and says when the list could not be loaded", () => {
    // GIVEN
    const full = Array.from({ length: 20 }, (_, i) => schedule(`s-${i}`));
    const { rerender } = render(<EmailReports siteId="site-1" reports={[]} schedules={full} />);

    // THEN
    expect(screen.queryByRole("form", { name: "New email report" })).not.toBeInTheDocument();
    expect(screen.getByText(/up to 20 email reports/)).toBeInTheDocument();

    // WHEN
    rerender(<EmailReports siteId="site-1" reports={[]} schedules={null} />);

    // THEN
    expect(screen.getByText(/couldn’t be loaded/)).toBeInTheDocument();
    expect(screen.getByRole("form", { name: "New email report" })).toBeInTheDocument();
  });
});

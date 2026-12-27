import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ReportEmailLink, tokenOf } from "@/components/emails/ReportEmailLink";

const actions = vi.hoisted(() => ({ confirmReportEmails: vi.fn(), unsubscribeReportEmails: vi.fn() }));
vi.mock("@/lib/data/report-email-actions", () => actions);

const TOKEN = "abcdefghijklmnopqrstuvwxyz0123456789_-ABCDE";
const subscription = (status: "active" | "unsubscribed") => ({
  email: "partner@example.org",
  site_name: "example.com",
  report_name: "Overview",
  frequency: "weekly" as const,
  status,
});

describe("tokenOf", () => {
  it("reads the token of the fragment", () => {
    expect(tokenOf(`#token=${TOKEN}`)).toBe(TOKEN);
    expect(tokenOf("")).toBe("");
    expect(tokenOf("#other=1")).toBe("");
  });
});

describe("the links in report emails", () => {
  beforeEach(() => {
    actions.confirmReportEmails.mockReset().mockResolvedValue({ ok: true, subscription: subscription("active") });
    actions.unsubscribeReportEmails.mockReset().mockResolvedValue({ ok: true, subscription: subscription("unsubscribed") });
  });
  afterEach(() => window.history.replaceState(null, "", "/"));

  it("confirms only when the button is pressed, and takes the token out of the address bar", async () => {
    // GIVEN
    window.history.replaceState(null, "", `/emails/confirm#token=${TOKEN}`);
    const user = userEvent.setup();
    render(<ReportEmailLink kind="confirm" />);
    await waitFor(() => expect(window.location.hash).toBe(""));
    expect(window.location.pathname).toBe("/emails/confirm");
    expect(actions.confirmReportEmails).not.toHaveBeenCalled();

    // WHEN
    await user.click(screen.getByRole("button", { name: "Confirm" }));

    // THEN
    expect(actions.confirmReportEmails).toHaveBeenCalledWith(TOKEN);
    expect(await screen.findByRole("status")).toHaveTextContent(
      "partner@example.org now gets the weekly Overview report of example.com.",
    );
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
  });

  it("unsubscribes", async () => {
    // GIVEN
    window.history.replaceState(null, "", `/emails/unsubscribe#token=${TOKEN}`);
    const user = userEvent.setup();
    render(<ReportEmailLink kind="unsubscribe" />);

    // WHEN
    await user.click(await screen.findByRole("button", { name: "Unsubscribe" }));

    // THEN
    expect(actions.unsubscribeReportEmails).toHaveBeenCalledWith(TOKEN);
    expect(await screen.findByRole("status")).toHaveTextContent("partner@example.org no longer gets the weekly Overview report");
  });

  it("says the link is unknown without a token, and shows the reason of a refused one", async () => {
    // GIVEN
    window.history.replaceState(null, "", "/emails/confirm");
    const { unmount } = render(<ReportEmailLink kind="confirm" />);

    // THEN
    expect(await screen.findByRole("alert")).toHaveTextContent("unknown or has expired");
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
    unmount();

    // GIVEN
    actions.confirmReportEmails.mockResolvedValue({ ok: false, error: "reportEmails.failed" });
    window.history.replaceState(null, "", `/emails/confirm#token=${TOKEN}`);
    const user = userEvent.setup();
    render(<ReportEmailLink kind="confirm" />);

    // WHEN
    await user.click(await screen.findByRole("button", { name: "Confirm" }));

    // THEN
    expect(await screen.findByRole("alert")).toHaveTextContent("Something went wrong");
    expect(screen.getByRole("button", { name: "Confirm" })).toBeEnabled();
  });
});

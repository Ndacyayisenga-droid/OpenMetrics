import { render, screen, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import BillingPage from "@/app/(app)/billing/page";
import { createHandlers } from "@/mocks/handlers";
import { server } from "@/mocks/node";
import { seeds } from "@/mocks/seeds";

vi.mock("next/server", async (importOriginal) => ({
  ...(await importOriginal<typeof import("next/server")>()),
  connection: async () => {},
}));

const billable = () => screen.getByText("billable events").previousElementSibling;

async function renderPage() {
  render(await BillingPage());
}

describe("Billing & Usage page", () => {
  // The mock's ledger has December 2026 up to the 12th.
  beforeEach(() => vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-13T10:00:00Z") }));
  afterEach(() => vi.useRealTimers());

  it("shows this month's billable events from the ledger, up to the last counted day, and the months before", async () => {
    await renderPage();

    expect(billable()).toHaveTextContent("640,000");
    expect(screen.getByText(/^Counted through Dec 12, 2026 \(UTC\)\./)).toBeInTheDocument();
    expect(screen.getByText("Websites: 1")).toBeInTheDocument();
    // The chart's values as a table for screen readers: one row per month, this month last.
    const history = screen.getByRole("table", { name: "Usage History" });
    const rows = within(history).getAllByRole("row").slice(1);
    expect(rows.length).toBeGreaterThan(1);
    expect(within(rows.at(-1)!).getByRole("rowheader")).toHaveTextContent(/^Dec/);
    expect(within(rows.at(-1)!).getByRole("cell")).toHaveTextContent("640,000");
  });

  it("says when no day of the month is counted yet", async () => {
    server.use(
      ...createHandlers({
        ...seeds,
        getUsage: () => ({
          organization_id: "o",
          from: "2026-08-01",
          to: "2026-12-13",
          ledger_complete_through: null,
          totals: { billable_events: 0, duplicate_events: 0, rejected_events: 0 },
          days: [],
          sites: [],
        }),
      }),
    );

    await renderPage();

    expect(screen.getByText(/^No day of this month is counted yet\./)).toBeInTheDocument();
    expect(billable()).toHaveTextContent(/^0$/);
  });

  it("marks plans and payment as coming soon, without prices or upgrade buttons", async () => {
    await renderPage();

    expect(screen.getByText("Coming soon")).toBeInTheDocument();
    expect(screen.getByText("Open Metrics is free during early access.")).toBeInTheDocument();
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
    expect(screen.queryByText(/\$|€/)).not.toBeInTheDocument();
  });
});

import { render, screen, within } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import BillingPage from "@/app/(app)/billing/page";
import { createHandlers } from "@/mocks/handlers";
import { server } from "@/mocks/node";
import { seeds } from "@/mocks/seeds";
import type { Schemas } from "@openmetrics/api-client";

vi.mock("next/server", async (importOriginal) => ({
  ...(await importOriginal<typeof import("next/server")>()),
  connection: async () => {},
}));

const production = () => screen.getByText("billable events in production").previousElementSibling;

const period = (changes: Partial<Schemas["UsagePeriod"]> = {}): Schemas["UsagePeriod"] => ({
  starts_on: "2026-12-01",
  ends_on: "2026-12-31",
  complete_through: "2026-12-12",
  plan: { id: "team", name: "Team" },
  production_events: 600_000,
  non_production_events: 40_000,
  production_allowance: null,
  non_production_allowance: null,
  production_forecast: 1_550_000,
  ...changes,
});

function withPeriod(changes: Partial<Schemas["UsagePeriod"]>) {
  server.use(
    ...createHandlers({
      ...seeds,
      getUsage: (request) => ({ ...(seeds.getUsage?.(request) as Schemas["Usage"]), current_period: period(changes) }),
    }),
  );
}

async function renderPage() {
  render(await BillingPage());
}

describe("Billing & Usage page", () => {
  // The mock's ledger has December 2026 up to the 12th.
  beforeEach(() => vi.useFakeTimers({ toFake: ["Date"], now: new Date("2026-12-13T10:00:00Z") }));
  afterEach(() => vi.useRealTimers());

  it("shows this month's production events from the ledger, up to the last counted day, and the months before", async () => {
    await renderPage();

    expect(production()).toHaveTextContent("600,000");
    expect(screen.getByText("No limit on your plan.")).toBeInTheDocument();
    expect(screen.queryByRole("progressbar")).not.toBeInTheDocument();
    expect(screen.getByText("Other environments: 40,000 billable events (no limit)")).toBeInTheDocument();
    expect(screen.getByText("At this pace, about 1,550,000 by Dec 31, 2026.")).toBeInTheDocument();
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
          current_period: period({
            complete_through: null,
            production_events: 0,
            non_production_events: 0,
            production_forecast: null,
          }),
        }),
      }),
    );

    await renderPage();

    expect(screen.getByText(/^No day of this month is counted yet\./)).toBeInTheDocument();
    expect(production()).toHaveTextContent(/^0$/);
    expect(screen.queryByText(/^At this pace/)).not.toBeInTheDocument();
  });

  it("shows the share of the plan's allowances used", async () => {
    withPeriod({ production_allowance: 1_000_000, non_production_allowance: 50_000 });

    await renderPage();

    expect(screen.getByText("of 1,000,000 included this month")).toBeInTheDocument();
    expect(screen.getByRole("progressbar", { name: "Share of the included events used" })).toHaveAttribute(
      "aria-valuenow",
      "60",
    );
    expect(screen.getByText("Other environments: 40,000 billable events (of 50,000 included)")).toBeInTheDocument();
  });

  it("fills the bar at most once the allowance is used up", async () => {
    withPeriod({ production_allowance: 500_000 });

    await renderPage();

    expect(screen.getByRole("progressbar")).toHaveAttribute("aria-valuenow", "100");
  });

  it("marks plans and payment as coming soon, without prices or upgrade buttons", async () => {
    await renderPage();

    expect(screen.getByText("Coming soon")).toBeInTheDocument();
    expect(screen.getByText("Your plan: Early access")).toBeInTheDocument();
    expect(screen.getByText("Open Metrics is free during early access.")).toBeInTheDocument();
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
    expect(screen.queryByText(/\$|€/)).not.toBeInTheDocument();
  });
});

import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import BillingPage from "@/app/[lang]/(app)/billing/page";
import { navigation } from "@/components/billing/PlanPanel";
import { http, HttpResponse } from "msw";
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

async function renderPage(checkout?: string) {
  render(await BillingPage({ searchParams: Promise.resolve(checkout ? { checkout } : {}) }));
}

const plan = (id: string, name: string, events: number | null, mfa = true): Schemas["BillingPlan"] => ({
  id,
  name,
  entitlements: {
    events: { included: true, limit: events },
    non_production_events: { included: events !== null, limit: events === null ? null : events / 10 },
    team_members: { included: true, limit: 10 },
    api_keys: { included: true, limit: 50 },
    shared_links: { included: true, limit: 50 },
    require_mfa: { included: mfa, limit: null },
  },
});

const billing = (changes: Partial<Schemas["Billing"]> = {}): Schemas["Billing"] => ({
  organization_id: "o",
  enabled: true,
  plan: plan("early_access", "Early access", null, false),
  status: "none",
  trial_ends_at: null,
  current_period_ends_at: null,
  cancel_at_period_end: false,
  trial_available: true,
  can_manage: true,
  plans: [plan("team", "Team", 1_000_000), plan("business", "Business", 10_000_000)],
  ...changes,
});

function withBilling(changes: Partial<Schemas["Billing"]>) {
  server.use(...createHandlers({ ...seeds, getBilling: () => billing(changes) }));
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

  describe("with billing through Stripe", () => {
    it("lets an owner choose a plan and sends them to Stripe's checkout", async () => {
      withBilling({});
      const assign = vi.spyOn(navigation, "assign").mockImplementation(() => {});
      let sent: unknown;
      server.use(
        http.post("*/api/v1/organizations/:organization_id/billing/checkout", async ({ request }) => {
          sent = { body: await request.json(), key: request.headers.get("Idempotency-Key") };
          return HttpResponse.json({ url: "https://checkout.stripe.com/c/pay/cs_test_1" }, { status: 201 });
        }),
      );
      await renderPage();
      vi.useRealTimers();

      expect(screen.queryByText("Coming soon")).not.toBeInTheDocument();
      expect(screen.getByText(/^Your first subscription starts with a free trial\./)).toBeInTheDocument();
      // The comparison: the current plan first, then the plans offered, feature by feature.
      const table = screen.getByRole("table", { name: "Compare plans" });
      const headers = within(table).getAllByRole("columnheader").map((header) => header.textContent);
      expect(headers).toEqual(["Feature", "Early accessYour plan", "Team", "Business"]);
      const events = within(table).getByRole("rowheader", { name: "Production events per month" }).closest("tr")!;
      expect(within(events).getAllByRole("cell").map((cell) => cell.textContent)).toEqual([
        "No limit",
        "1,000,000",
        "10,000,000",
      ]);
      const mfa = within(table).getByRole("rowheader", { name: "Requiring two-factor authentication" }).closest("tr")!;
      expect(within(mfa).getAllByRole("cell").map((cell) => cell.textContent)).toEqual(["Not included", "Included", "Included"]);
      await userEvent.click(screen.getByRole("button", { name: "Choose Team" }));

      await waitFor(() => expect(assign).toHaveBeenCalledWith("https://checkout.stripe.com/c/pay/cs_test_1"));
      expect(sent).toMatchObject({ body: { plan_id: "team" }, key: expect.any(String) });
      assign.mockRestore();
    });

    it("says why checkout failed and stays on the page", async () => {
      withBilling({ trial_available: false });
      const assign = vi.spyOn(navigation, "assign").mockImplementation(() => {});
      server.use(
        http.post("*/api/v1/organizations/:organization_id/billing/checkout", () =>
          HttpResponse.json(
            { type: "https://docs.open-metrics.com/problems/conflict", title: "x", status: 409, code: "conflict", request_id: "t" },
            { status: 409, headers: { "Content-Type": "application/problem+json" } },
          ),
        ),
      );
      await renderPage();
      vi.useRealTimers();

      expect(screen.queryByText(/free trial/)).not.toBeInTheDocument();
      await userEvent.click(screen.getByRole("button", { name: "Choose Business" }));

      expect(await screen.findByRole("alert")).toHaveTextContent(/already has a subscription/);
      expect(assign).not.toHaveBeenCalled();
      assign.mockRestore();
    });

    it("offers the portal during a subscription and says where it stands", async () => {
      withBilling({
        plan: plan("team", "Team", 1_000_000),
        status: "active",
        current_period_ends_at: "2027-01-15T10:00:00Z",
        cancel_at_period_end: true,
      });
      const assign = vi.spyOn(navigation, "assign").mockImplementation(() => {});
      await renderPage();
      vi.useRealTimers();

      expect(screen.getByText("Your plan: Team")).toBeInTheDocument();
      expect(screen.getByText(/the subscription ends on Jan 15, 2027/)).toBeInTheDocument();
      expect(screen.queryByRole("button", { name: /^Choose/ })).not.toBeInTheDocument();
      await userEvent.click(screen.getByRole("button", { name: "Manage billing" }));

      // The contract's example portal session.
      await waitFor(() => expect(assign).toHaveBeenCalledWith(expect.stringMatching(/^https:\/\/billing\.stripe\.com\//)));
      assign.mockRestore();
    });

    it("warns about a failed payment and shows members other than owners no buttons", async () => {
      withBilling({ plan: plan("team", "Team", 1_000_000), status: "past_due", can_manage: false });

      await renderPage();

      expect(screen.getByText(/The last payment failed/)).toBeInTheDocument();
      expect(screen.getAllByText("Only owners can change the plan or the payment details.")).toHaveLength(2);
      expect(screen.queryByRole("button")).not.toBeInTheDocument();
      expect(screen.queryByRole("table", { name: "Invoices" })).not.toBeInTheDocument();
    });

    it("thanks the owner after checkout", async () => {
      withBilling({ status: "none" });

      await renderPage("success");

      expect(screen.getByRole("status")).toHaveTextContent("Stripe is setting up the subscription");
    });

    it("lists the invoices with Stripe's links for owners", async () => {
      withBilling({ plan: plan("team", "Team", 1_000_000), status: "active" });

      await renderPage();

      const table = screen.getByRole("table", { name: "Invoices" });
      const rows = within(table).getAllByRole("row").slice(1);
      // The contract's example: an open invoice and a paid one.
      expect(within(rows[0]!).getAllByRole("cell").map((cell) => cell.textContent)).toEqual([
        "Feb 11, 2027",
        "4F2A1B3C-0002",
        "Due",
        "€59.50",
        "PayPDF",
      ]);
      expect(within(rows[0]!).getByRole("link", { name: "Pay" })).toHaveAttribute(
        "href",
        "https://invoice.stripe.com/i/acct_1Qabc/test_YWNjdF8x",
      );
      expect(within(rows[1]!).getByRole("link", { name: "View" })).toBeInTheDocument();
      expect(screen.getByText("To change the plan, open Manage billing: Stripe prorates the price.")).toBeInTheDocument();
    });

    it("says when the invoices could not be loaded", async () => {
      withBilling({ plan: plan("team", "Team", 1_000_000), status: "active" });
      server.use(
        http.get("*/api/v1/organizations/:organization_id/billing/invoices", () =>
          HttpResponse.json(
            { type: "https://docs.open-metrics.com/problems/service_unavailable", title: "x", status: 503, code: "service_unavailable", request_id: "t" },
            { status: 503, headers: { "Content-Type": "application/problem+json" } },
          ),
        ),
      );

      await renderPage();

      expect(screen.getByText(/The invoices could not be loaded/)).toBeInTheDocument();
    });

    it("shows the limit state of the period in the usage", async () => {
      withBilling({});
      server.use(
        ...createHandlers({
          ...seeds,
          getBilling: () => billing({}),
          getQuota: () => ({
            organization_id: "o",
            period_starts_on: "2026-12-01",
            period_ends_on: "2026-12-31",
            production: { state: "soft", events: 850_000, allowance: 1_000_000, grace_ends_at: null, refused_until: null },
            non_production: { state: "normal", events: 0, allowance: null, grace_ends_at: null, refused_until: null },
          }),
        }),
      );

      await renderPage();

      expect(screen.getByText("Your organization has used 85% of its production event allowance this month.")).toBeInTheDocument();
    });
  });
});

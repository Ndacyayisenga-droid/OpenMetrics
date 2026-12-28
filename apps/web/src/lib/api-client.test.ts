import { createApiClient, unwrap, type Schemas } from "@openmetrics/api-client";
import { describe, expect, expectTypeOf, it } from "vitest";

// The web app talks to the backend only through the client generated from contracts/openapi.yaml.
describe("@openmetrics/api-client in apps/web", () => {
  it("is importable and returns contract types", async () => {
    const usage: Schemas["Usage"] = {
      organization_id: "0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80",
      from: "2026-12-01",
      to: "2026-12-31",
      ledger_complete_through: null,
      totals: { billable_events: 0, duplicate_events: 0, rejected_events: 0 },
      days: [],
      sites: [],
      current_period: {
        starts_on: "2026-12-01",
        ends_on: "2026-12-31",
        complete_through: null,
        plan: { id: "early_access", name: "Early access" },
        production_events: 0,
        non_production_events: 0,
        production_allowance: null,
        non_production_allowance: null,
        production_forecast: null,
      },
    };
    const client = createApiClient({
      baseUrl: "http://backend.test",
      fetch: async () => Response.json(usage),
    });

    const result = await unwrap(
      client.GET("/api/v1/organizations/{organization_id}/usage", {
        params: { path: { organization_id: usage.organization_id } },
      }),
    );

    expect(result).toEqual(usage);
    // Assignable both ways: openapi-fetch spells allOf intersections differently, so the
    // types are equivalent rather than identical.
    expectTypeOf(result).toExtend<Schemas["Usage"]>();
    expectTypeOf<Schemas["Usage"]>().toExtend<typeof result>();
  });
});

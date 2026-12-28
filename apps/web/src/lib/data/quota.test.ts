import type { Schemas } from "@openmetrics/api-client";
import { http, HttpResponse } from "msw";
import { describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import { getQuotaNotice, toQuotaNotice } from "@/lib/data/quota";

vi.mock("server-only", () => ({}));

type Scope = Schemas["QuotaScope"];

const normal: Scope = { state: "normal", events: 10, allowance: 1000, grace_ends_at: null, refused_until: null };

const quota = (production: Scope, nonProduction: Scope = normal): Schemas["Quota"] => ({
  organization_id: "o",
  period_starts_on: "2026-12-01",
  period_ends_on: "2026-12-31",
  production,
  non_production: nonProduction,
});

describe("toQuotaNotice", () => {
  it("shows nothing while both scopes are normal", () => {
    expect(toQuotaNotice(quota(normal))).toBeNull();
  });

  it("shows the more severe scope, production when both are equal", () => {
    const grace: Scope = { state: "grace", events: 1200, allowance: 1000, grace_ends_at: "2026-12-27T04:00:00Z", refused_until: null };
    const soft: Scope = { ...normal, state: "soft", events: 850 };

    expect(toQuotaNotice(quota(soft, grace))).toEqual({
      state: "grace",
      scope: "non_production",
      events: 1200,
      allowance: 1000,
      graceEndsAt: "2026-12-27T04:00:00Z",
      refusedUntil: null,
    });
    expect(toQuotaNotice(quota(soft, soft))?.scope).toBe("production");
  });
});

describe("getQuotaNotice", () => {
  it("shows nothing for the mock organization, which has no limits", async () => {
    expect(await getQuotaNotice()).toBeNull();
  });

  it("loads the organization's quota", async () => {
    server.use(
      http.get("*/api/v1/organizations/:id/quota", () =>
        HttpResponse.json(quota({ ...normal, state: "hard", events: 1100, grace_ends_at: "2026-12-20T00:00:00Z", refused_until: "2027-01-01T00:00:00Z" })),
      ),
    );

    expect(await getQuotaNotice()).toMatchObject({ state: "hard", scope: "production", refusedUntil: "2027-01-01T00:00:00Z" });
  });

  it("shows nothing instead of failing the page when the quota cannot be loaded", async () => {
    server.use(
      http.get("*/api/v1/organizations/:id/quota", () =>
        HttpResponse.json(
          { type: "https://docs.open-metrics.com/problems/internal_error", title: "x", status: 500, code: "internal_error", request_id: "t" },
          { status: 500, headers: { "Content-Type": "application/problem+json" } },
        ),
      ),
    );

    expect(await getQuotaNotice()).toBeNull();
  });
});

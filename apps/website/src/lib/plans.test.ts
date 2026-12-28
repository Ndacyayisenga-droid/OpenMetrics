import { describe, expect, it, vi } from "vitest";
import { fetchPlans } from "./plans";

const PLAN = {
  id: "early_access",
  name: "Early access",
  entitlements: {
    events: { included: true, limit: null },
    non_production_events: { included: true, limit: null },
    team_members: { included: true, limit: 500 },
    api_keys: { included: true, limit: 50 },
    shared_links: { included: true, limit: 50 },
    require_mfa: { included: true, limit: null },
  },
};

describe("fetchPlans", () => {
  it("reads the plans from the backend's public endpoint", async () => {
    const send = vi.fn(async () => Response.json({ data: [PLAN, { broken: true }] })) as unknown as typeof fetch;
    await expect(fetchPlans("http://backend:8080", send)).resolves.toEqual([PLAN]);
    expect(vi.mocked(send).mock.calls[0]?.[0]).toBe("http://backend:8080/api/v1/public/plans");
  });

  it("gives nothing when the backend is not configured, fails or does not answer", async () => {
    await expect(fetchPlans(null)).resolves.toBeNull();
    const failing = vi.fn(async () => new Response("", { status: 503 })) as unknown as typeof fetch;
    await expect(fetchPlans("http://backend:8080", failing)).resolves.toBeNull();
    const offline = vi.fn(async () => {
      throw new TypeError("fetch failed");
    }) as unknown as typeof fetch;
    await expect(fetchPlans("http://backend:8080", offline)).resolves.toBeNull();
  });
});

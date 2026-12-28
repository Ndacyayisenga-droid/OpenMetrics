import { beforeEach, describe, expect, it } from "vitest";
import { fixtureResponse, resetFixtures } from "@/lib/fixtures";

const base = "/internal/admin/v1/organizations/01936f3e-1b2c-7d4e-8f5a-6b7c8d9e0f10";

describe("fixtures", () => {
  beforeEach(() => resetFixtures());

  it("finds the organization by name, email and hostname, not by a part of an email", async () => {
    for (const q of ["acme", "jane@acme.example", "shop.acme.example"]) {
      const body = await fixtureResponse("GET", `/internal/admin/v1/organizations?q=${q}`).json();
      expect(body.data, q).toHaveLength(1);
    }
    const none = await fixtureResponse("GET", "/internal/admin/v1/organizations?q=jane@").json();
    expect(none.data).toHaveLength(0);
  });

  it("gives and revokes an override, and records both", async () => {
    const created = await fixtureResponse("POST", `${base}/overrides`,
      { feature: "events", quantity: 5, ends_on: "2027-01-30", reason: "Ticket 1" }).json();
    expect(created.active).toBe(true);
    expect((await fixtureResponse("GET", base).json()).plan.overridden).toBe(true);

    const revoked = await fixtureResponse("POST", `${base}/overrides/${created.id}/revoke`, { reason: "Done" }).json();
    expect(revoked.active).toBe(false);
    expect((await fixtureResponse("GET", base).json()).plan.overridden).toBe(false);
    const audit = await fixtureResponse("GET", "/internal/admin/v1/audit").json();
    expect(audit.data.map((entry: { action: string }) => entry.action)).toContain("plan_override.revoked");
  });

  it("flags and resolves once", async () => {
    const flag = await fixtureResponse("POST", `${base}/abuse-flags`, { category: "spam", note: "Spam" }).json();
    const resolved = await fixtureResponse("POST", `${base}/abuse-flags/${flag.id}/resolve`, { reason: "Gone" }).json();
    const again = await fixtureResponse("POST", `${base}/abuse-flags/${flag.id}/resolve`, { reason: "Again" }).json();

    expect(resolved.resolution).toBe("Gone");
    expect(again.resolution).toBe("Gone");
  });

  it("answers 404 for another organization", () => {
    expect(fixtureResponse("GET", "/internal/admin/v1/organizations/01936f3e-0000-7000-8000-000000000000").status)
      .toBe(404);
  });
});

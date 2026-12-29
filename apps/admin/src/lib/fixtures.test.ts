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

  it("serves the analytics of a site the grant covers, and refuses the others", async () => {
    const shop = await fixtureResponse("GET", `${base}/sites/01936f3e-2c3d-7e4f-9a0b-1c2d3e4f5a01/overview?range=7d`);
    const blog = await fixtureResponse("GET", `${base}/sites/01936f3e-2c3d-7e4f-9a0b-1c2d3e4f5a02/overview`);

    expect(shop.status).toBe(200);
    expect((await shop.json()).visitors).toBe(280);
    expect(blog.status).toBe(403);
    expect((await blog.json()).code).toBe("support_access_required");
  });

  it("suspends a scope once and lifts it once", async () => {
    const input = { site_id: null, reason: "Spam", notice: "Your sites send spam." };
    const created = await fixtureResponse("POST", `${base}/suspensions`, input);
    const again = await fixtureResponse("POST", `${base}/suspensions`, input);
    const id = (await created.json()).id;
    const lifted = await fixtureResponse("POST", `/internal/admin/v1/suspensions/${id}/lift`, { reason: "Fixed" });
    const liftedAgain = await fixtureResponse("POST", `/internal/admin/v1/suspensions/${id}/lift`, { reason: "Again" });

    expect(created.status).toBe(201);
    expect(again.status).toBe(409);
    expect((await lifted.json()).active).toBe(false);
    expect(liftedAgain.status).toBe(409);
    expect((await fixtureResponse("GET", base).json()).suspensions).toHaveLength(1);
  });

  it("cancels an account deletion once and unblocks the member", async () => {
    const before = (await fixtureResponse("GET", base).json()).members[1];
    const path = `/internal/admin/v1/account-deletions/${before.account_deletion.request_id}/cancel`;

    const cancelled = await fixtureResponse("POST", path, { reason: "Ticket 4810" });
    const again = await fixtureResponse("POST", path, { reason: "Again" });

    expect(before.disabled).toBe(true);
    expect(cancelled.status).toBe(204);
    expect(again.status).toBe(409);
    const after = (await fixtureResponse("GET", base).json()).members[1];
    expect(after).toMatchObject({ disabled: false, account_deletion: null });
    expect(fixtureResponse("POST", "/internal/admin/v1/account-deletions/01937d40-0000-7000-8000-000000000000/cancel",
      { reason: "Ticket" }).status).toBe(404);
  });

  it("answers 404 for another organization", () => {
    expect(fixtureResponse("GET", "/internal/admin/v1/organizations/01936f3e-0000-7000-8000-000000000000").status)
      .toBe(404);
  });
});

import { http, HttpResponse } from "msw";
import { describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import { getTeam } from "@/lib/data/team";

vi.mock("server-only", () => ({}));

const ORGANIZATION = { id: "org-1", name: "Example Ltd", role: "owner" as const, require_mfa: false, created_at: "2026-12-13T09:00:00Z" };
const failure = (status: number) =>
  HttpResponse.json(
    { type: "https://docs.open-metrics.com/problems/x", title: "x", status, code: status === 401 ? "unauthorized" : "internal_error", request_id: "t" },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

describe("getTeam", () => {
  it("loads the members, the invitations and the caller", async () => {
    // WHEN
    const team = await getTeam(ORGANIZATION, true);

    // THEN the contract's examples
    expect(team).toMatchObject({ organizationId: "org-1", organizationName: "Example Ltd", role: "owner" });
    expect(team.userId).toMatch(/^[0-9a-f-]{36}$/);
    expect(team.members?.length).toBeGreaterThan(0);
    expect(team.invitations?.length).toBeGreaterThan(0);
  });

  it("does not ask for invitations without the right to manage members", async () => {
    // GIVEN
    let asked = false;
    server.use(
      http.get("*/api/v1/organizations/:organization_id/invitations", () => {
        asked = true;
        return HttpResponse.json({ data: [] });
      }),
    );

    // WHEN
    const team = await getTeam({ ...ORGANIZATION, role: "viewer" }, false);

    // THEN
    expect(team.invitations).toBeNull();
    expect(asked).toBe(false);
  });

  it("leaves out a list the backend cannot read, but fails for other errors", async () => {
    // GIVEN
    server.use(
      http.get("*/api/v1/organizations/:organization_id/members", () => failure(500)),
      http.get("*/api/v1/organizations/:organization_id/invitations", () => failure(503)),
    );

    // WHEN
    const team = await getTeam(ORGANIZATION, true);

    // THEN
    expect(team.members).toBeNull();
    expect(team.invitations).toBeNull();

    // WHEN the session has expired
    server.use(http.get("*/api/v1/organizations/:organization_id/members", () => failure(401)));

    // THEN
    await expect(getTeam(ORGANIZATION, true)).rejects.toThrow();
  });
});

import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import { cookieJar } from "@/mocks/cookie-jar";
import { ORGANIZATION_COOKIE } from "@/lib/organization-cookie";
import {
  acceptInvitation,
  changeMemberRole,
  describeInvitation,
  inviteMember,
  leaveOrganization,
  removeMember,
  resendInvitation,
  revokeInvitation,
} from "@/lib/data/team-actions";

const revalidatePath = vi.hoisted(() => vi.fn());
vi.mock("next/cache", () => ({ revalidatePath }));
vi.mock("server-only", () => ({}));

const problem = (status: number, code: string, errors?: { pointer: string; code: string; detail: string }[]) =>
  HttpResponse.json(
    { type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, request_id: "test", errors },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

const TOKEN = "kq3V9xZr1mT8pW2sY6bN4cH0fJ7dL5aQ9eR3uI1oP2g";
const INVITATIONS = "*/api/v1/organizations/:organization_id/invitations";

type Sent = { method: string; path: string; body: unknown; key: string | null };

/** Records every request to the Team operations and answers with `status`. */
function recording(status: number, body: Record<string, unknown> | null = null): Sent[] {
  const sent: Sent[] = [];
  const record = async ({ request }: { request: Request }) => {
    const text = await request.text();
    sent.push({
      method: request.method,
      path: new URL(request.url).pathname,
      body: text ? JSON.parse(text) : null,
      key: request.headers.get("Idempotency-Key"),
    });
    return status === 204 ? new HttpResponse(null, { status }) : HttpResponse.json(body, { status });
  };
  server.use(
    http.post("*/api/v1/organizations/:organization_id/*", record),
    http.patch("*/api/v1/organizations/:organization_id/members/:user_id", record),
    http.delete("*/api/v1/organizations/:organization_id/*", record),
    http.post("*/api/v1/invitations/*", record),
  );
  return sent;
}

describe("Team actions", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("invites with the Idempotency-Key and refreshes the pages", async () => {
    // GIVEN
    const sent = recording(201, { id: "i-1" });

    // WHEN
    const result = await inviteMember("org-1", { email: "grace@example.com", role: "editor" }, "key-1");

    // THEN
    expect(result).toEqual({ ok: true, value: { id: "i-1" } });
    expect(sent).toEqual([
      { method: "POST", path: "/api/v1/organizations/org-1/invitations", body: { email: "grace@example.com", role: "editor" }, key: "key-1" },
    ]);
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it("sends each change to its operation", async () => {
    // GIVEN
    const sent = recording(204);

    // GIVEN the organization left is the one shown
    cookieJar.set(ORGANIZATION_COOKIE, "org-1");

    // WHEN
    await revokeInvitation("org-1", "i-1", "k1");
    await removeMember("org-1", "u-1", "k2");
    await leaveOrganization("org-1", "k3");

    // THEN
    expect(sent.map(({ method, path, key }) => `${method} ${path} ${key}`)).toEqual([
      "DELETE /api/v1/organizations/org-1/invitations/i-1 k1",
      "DELETE /api/v1/organizations/org-1/members/u-1 k2",
      "POST /api/v1/organizations/org-1/leave k3",
    ]);
    expect(cookieJar.has(ORGANIZATION_COOKIE)).toBe(false);
  });

  it("changes a role and resends", async () => {
    // GIVEN
    const sent = recording(200, { id: "x" });

    // WHEN
    expect(await changeMemberRole("org-1", "u-1", "admin", "k1")).toEqual({ ok: true, value: { id: "x" } });
    expect(await resendInvitation("org-1", "i-1", "k2")).toEqual({ ok: true, value: { id: "x" } });

    // THEN
    expect(sent).toEqual([
      { method: "PATCH", path: "/api/v1/organizations/org-1/members/u-1", body: { role: "admin" }, key: "k1" },
      { method: "POST", path: "/api/v1/organizations/org-1/invitations/i-1/resend", body: null, key: "k2" },
    ]);
  });

  it.each([
    [problem(409, "conflict"), { error: "team.inviteConflict", keepKey: false }],
    [problem(403, "forbidden"), { error: "team.forbidden", keepKey: false }],
    [problem(422, "validation_failed", [{ pointer: "/email", code: "invalid_format", detail: "x" }]), { error: "team.emailInvalid", emailField: true, keepKey: false }],
    [problem(422, "validation_failed", [{ pointer: "/role", code: "invalid_value", detail: "x" }]), { error: "team.invalid", keepKey: false }],
    [problem(503, "service_unavailable"), { error: "team.providerUnavailable", keepKey: true }],
    [problem(500, "internal_error"), { error: "team.inviteFailed", keepKey: true }],
  ])("explains a refused invitation (%#)", async (response, expected) => {
    // GIVEN
    server.use(http.post(INVITATIONS, () => response));

    // WHEN / THEN
    expect(await inviteMember("org-1", { email: "x@example.com", role: "viewer" }, "k")).toEqual({ ok: false, ...expected });
  });

  it("explains the last owner", async () => {
    // GIVEN
    server.use(
      http.patch("*/api/v1/organizations/:organization_id/members/:user_id", () => problem(409, "conflict")),
      http.post("*/api/v1/organizations/:organization_id/leave", () => problem(409, "conflict")),
      http.delete("*/api/v1/organizations/:organization_id/members/:user_id", () => problem(404, "not_found")),
    );

    // WHEN / THEN
    expect(await changeMemberRole("org-1", "u-1", "viewer", "k")).toEqual({ ok: false, error: "team.lastOwner", keepKey: false });
    expect(await leaveOrganization("org-1", "k")).toEqual({ ok: false, error: "team.lastOwner", keepKey: false });
    expect(await removeMember("org-1", "u-1", "k")).toEqual({ ok: false, error: "team.notFound", keepKey: false });
  });
});

describe("invitation actions", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("describes and accepts with the token in the body only", async () => {
    // GIVEN
    const sent = recording(200, { name: "Example Ltd" });

    // WHEN
    expect(await describeInvitation(TOKEN)).toEqual({ ok: true, value: { name: "Example Ltd" } });
    expect(await acceptInvitation(TOKEN, "k1")).toEqual({ ok: true, value: { name: "Example Ltd" } });

    // THEN
    expect(sent).toEqual([
      { method: "POST", path: "/api/v1/invitations/describe", body: { token: TOKEN }, key: null },
      { method: "POST", path: "/api/v1/invitations/accept", body: { token: TOKEN }, key: "k1" },
    ]);
    expect(revalidatePath).toHaveBeenCalledTimes(1);
    // The app shows the organization joined (the mock answered with this body for both calls).
    expect(cookieJar.has(ORGANIZATION_COOKIE)).toBe(true);
  });

  it("refuses a malformed token without calling the backend", async () => {
    // GIVEN
    const sent = recording(200, {});

    // WHEN / THEN
    expect(await describeInvitation("short")).toEqual({ ok: false, error: "invitation.unknown", keepKey: false });
    expect(await acceptInvitation("../x", "k")).toEqual({ ok: false, error: "invitation.unknown", keepKey: false });
    expect(sent).toEqual([]);
  });

  it.each([
    [problem(404, "not_found"), "invitation.unknown", false],
    [problem(403, "forbidden"), "invitation.otherAddress", false],
    [problem(409, "conflict"), "invitation.alreadyMember", false],
    [problem(500, "internal_error"), "invitation.failed", true],
  ])("explains a refused acceptance (%#)", async (response, error, keepKey) => {
    // GIVEN
    server.use(http.post("*/api/v1/invitations/accept", () => response));

    // WHEN / THEN
    expect(await acceptInvitation(TOKEN, "k")).toEqual({ ok: false, error, keepKey });
  });
});

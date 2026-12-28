import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import { grantSupportAccess, revokeSupportAccess } from "@/lib/data/support-access-actions";

const revalidatePath = vi.hoisted(() => vi.fn());
vi.mock("next/cache", () => ({ revalidatePath }));
vi.mock("server-only", () => ({}));

const ORG = "0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80";
const SITE = "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01";
const GRANT = "0193cc20-5a6b-7c8d-9e0f-1a2b3c4d5e6f";

const problem = (status: number, code: string) =>
  HttpResponse.json(
    { type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, request_id: "test" },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

type Sent = { method: string; url: string; body: unknown; key: string | null };

function recording(respond: () => Response): Sent[] {
  const sent: Sent[] = [];
  const record = async ({ request }: { request: Request }) => {
    const text = await request.text();
    sent.push({ method: request.method, url: new URL(request.url).pathname, body: text ? JSON.parse(text) : null, key: request.headers.get("Idempotency-Key") });
    return respond();
  };
  server.use(
    http.post("*/api/v1/organizations/:organization_id/support-access", record),
    http.post("*/api/v1/organizations/:organization_id/support-access/:grant_id/revoke", record),
  );
  return sent;
}

const grant = { id: GRANT, site_id: SITE, note: "Ticket", granted_by: ORG, created_at: "2026-12-28T09:00:00Z", expires_at: "2026-12-29T09:00:00Z", revoked_at: null, in_force: true, views: 0, last_viewed_at: null };

describe("Support access actions", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("grants access with a trimmed note and the Idempotency-Key, and refreshes Settings", async () => {
    // GIVEN
    const sent = recording(() => HttpResponse.json(grant, { status: 201 }));

    // WHEN
    const result = await grantSupportAccess(ORG, { siteId: SITE, hours: 24, note: "  Ticket  " }, "key-1");

    // THEN
    expect(result).toEqual({ ok: true, value: grant });
    expect(sent).toEqual([
      { method: "POST", url: `/api/v1/organizations/${ORG}/support-access`, body: { site_id: SITE, hours: 24, note: "Ticket" }, key: "key-1" },
    ]);
    expect(revalidatePath).toHaveBeenCalledWith("/settings");
  });

  it("sends no note when it is empty, and null for every site", async () => {
    const sent = recording(() => HttpResponse.json(grant, { status: 201 }));

    await grantSupportAccess(ORG, { siteId: null, hours: 1, note: "   " }, "key-2");

    expect(sent[0].body).toEqual({ site_id: null, hours: 1, note: null });
  });

  it("refuses bad input without calling the API", async () => {
    const sent = recording(() => HttpResponse.json(grant, { status: 201 }));

    expect(await grantSupportAccess(ORG, { siteId: "../x", hours: 24, note: "" }, "k")).toEqual({ ok: false, error: "support.grantFailed", keepKey: false });
    expect(await grantSupportAccess(ORG, { siteId: null, hours: 169, note: "" }, "k")).toEqual({ ok: false, error: "support.grantFailed", keepKey: false });
    expect(await revokeSupportAccess(ORG, "not-an-id", "k")).toEqual({ ok: false, error: "support.revokeFailed", keepKey: false });
    expect(sent).toEqual([]);
  });

  it("says when only owners may grant", async () => {
    recording(() => problem(403, "forbidden"));

    expect(await grantSupportAccess(ORG, { siteId: null, hours: 1, note: "" }, "k")).toEqual({ ok: false, error: "support.ownersOnly", keepKey: false });
  });

  it("revokes a grant with the Idempotency-Key", async () => {
    const revoked = { ...grant, in_force: false, revoked_at: "2026-12-28T10:00:00Z" };
    const sent = recording(() => HttpResponse.json(revoked));

    const result = await revokeSupportAccess(ORG, GRANT, "key-3");

    expect(result).toEqual({ ok: true, value: revoked });
    expect(sent).toEqual([{ method: "POST", url: `/api/v1/organizations/${ORG}/support-access/${GRANT}/revoke`, body: null, key: "key-3" }]);
  });
});

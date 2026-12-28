import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import { endOtherSessions, endSession, setMfaRequirement } from "@/lib/data/security-actions";

const revalidatePath = vi.hoisted(() => vi.fn());
vi.mock("next/cache", () => ({ revalidatePath }));
vi.mock("server-only", () => ({}));

const problem = (status: number, code: string, detail?: string) =>
  HttpResponse.json(
    { type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, detail, request_id: "test" },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

type Sent = { method: string; url: string; body: unknown; key: string | null };

/** Records the requests to the organization and session operations and answers with `respond`. */
function recording(respond: () => Response): Sent[] {
  const sent: Sent[] = [];
  const record = async ({ request }: { request: Request }) => {
    const text = await request.text();
    const url = new URL(request.url);
    sent.push({ method: request.method, url: url.pathname + url.search, body: text ? JSON.parse(text) : null, key: request.headers.get("Idempotency-Key") });
    return respond();
  };
  server.use(
    http.patch("*/api/v1/organizations/:organization_id", record),
    http.delete("*/api/v1/me/sessions", record),
    http.delete("*/api/v1/me/sessions/:session_id", record),
  );
  return sent;
}

describe("Security actions", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("requires two-factor authentication with the Idempotency-Key and refreshes the pages", async () => {
    // GIVEN
    const organization = { id: "org-1", name: "Example Ltd", role: "owner", require_mfa: true, created_at: "2026-12-13T09:00:00Z" };
    const sent = recording(() => HttpResponse.json(organization));

    // WHEN
    const result = await setMfaRequirement("org-1", true, "key-1");

    // THEN
    expect(result).toEqual({ ok: true, value: organization });
    expect(sent).toEqual([{ method: "PATCH", url: "/api/v1/organizations/org-1", body: { require_mfa: true }, key: "key-1" }]);
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it.each([
    ["Set up two-factor authentication for your own account before you require it.", "security.mfaOwnMissing"],
    ["Two-factor authentication cannot be required, because Open Metrics cannot check the identity provider's sign-in methods.", "security.mfaUnavailable"],
  ])("explains a refusal: %s", async (detail, message) => {
    recording(() => problem(409, "conflict", detail));

    expect(await setMfaRequirement("org-1", true, "key-1")).toEqual({ ok: false, error: message, keepKey: false });
    expect(revalidatePath).not.toHaveBeenCalled();
  });

  it("keeps the key after a server error, so a retry is the same change", async () => {
    recording(() => problem(500, "internal_error"));

    expect(await setMfaRequirement("org-1", false, "key-1")).toEqual({ ok: false, error: "security.mfaFailed", keepKey: true });
  });

  it("signs out one session, and counts one that is gone already as signed out", async () => {
    // GIVEN
    const sent = recording(() => new HttpResponse(null, { status: 204 }));

    // WHEN
    const result = await endSession("s-1", "key-1");

    // THEN
    expect(result).toEqual({ ok: true, value: undefined });
    expect(sent).toEqual([{ method: "DELETE", url: "/api/v1/me/sessions/s-1", body: null, key: "key-1" }]);
    expect(revalidatePath).toHaveBeenCalledWith("/settings");

    // WHEN it is gone
    recording(() => problem(404, "not_found"));

    // THEN
    expect(await endSession("s-1", "key-2")).toEqual({ ok: true, value: undefined });
  });

  it("refuses an invalid session ID without calling the API", async () => {
    const sent = recording(() => new HttpResponse(null, { status: 204 }));

    expect(await endSession("../me", "key-1")).toEqual({ ok: false, error: "security.endFailed", keepKey: false });
    expect(sent).toEqual([]);
  });

  it("signs out the other sessions, keeping this browser's", async () => {
    // GIVEN
    const sent = recording(() => new HttpResponse(null, { status: 204 }));

    // WHEN
    const kept = await endOtherSessions("s-current", "key-1");
    const unknown = await endOtherSessions(undefined, "key-2");
    const invalid = await endOtherSessions("not valid", "key-3");

    // THEN
    expect([kept, unknown, invalid]).toEqual([
      { ok: true, value: undefined },
      { ok: true, value: undefined },
      { ok: true, value: undefined },
    ]);
    expect(sent.map((request) => [request.url, request.key])).toEqual([
      ["/api/v1/me/sessions?except=s-current", "key-1"],
      ["/api/v1/me/sessions", "key-2"],
      ["/api/v1/me/sessions", "key-3"],
    ]);
  });

  it("explains when sessions cannot be signed out", async () => {
    recording(() => problem(503, "service_unavailable"));

    expect(await endOtherSessions("s-current", "key-1")).toEqual({ ok: false, error: "security.endFailed", keepKey: true });
    expect(await endSession("s-1", "key-2")).toEqual({ ok: false, error: "security.endFailed", keepKey: true });
  });
});

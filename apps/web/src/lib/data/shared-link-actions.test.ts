import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import { createSharedLink, revokeSharedLink, unlockSharedDashboard } from "@/lib/data/shared-link-actions";
import { loadSharedDashboard } from "@/lib/data/shared-dashboards";

const revalidatePath = vi.hoisted(() => vi.fn());
vi.mock("next/cache", () => ({ revalidatePath }));
const jar = vi.hoisted(() => ({ set: vi.fn() }));
vi.mock("next/headers", () => ({ cookies: async () => jar }));
vi.mock("server-only", () => ({}));

const problem = (status: number, code: string, errors?: { pointer: string; code: string; detail: string }[]) =>
  HttpResponse.json(
    { type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, request_id: "test", errors },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

const TOKEN = "kq3V9xZr1mT8pW2sY6bN4cH0fJ7dL5aQ9eR3uI1oP2g";
const INPUT = { name: "Board", sections: ["traffic" as const], password: null, expires_at: null };

describe("createSharedLink", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("creates the link with the Idempotency-Key and returns its token", async () => {
    // GIVEN
    let sent: { body: unknown; key: string | null } | undefined;
    server.use(
      http.post("*/api/v1/sites/:site_id/shared-links", async ({ request }) => {
        sent = { body: await request.json(), key: request.headers.get("Idempotency-Key") };
        return HttpResponse.json({ link: {}, token: TOKEN }, { status: 201 });
      }),
    );

    // WHEN
    const result = await createSharedLink("site-1", INPUT, "key-1");

    // THEN
    expect(result).toEqual({ ok: true, value: { token: TOKEN } });
    expect(sent).toEqual({ body: INPUT, key: "key-1" });
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it.each([
    [problem(422, "validation_failed", [{ pointer: "/name", code: "required", detail: "x" }]), { error: "sharing.nameInvalid", nameField: true, keepKey: false }],
    [problem(422, "validation_failed", [{ pointer: "/expires_at", code: "out_of_range", detail: "x" }]), { error: "sharing.expiryInvalid", keepKey: false }],
    [problem(409, "conflict"), { error: "sharing.limit", keepKey: false }],
    [problem(403, "forbidden"), { error: "sharing.forbidden", keepKey: false }],
    [problem(503, "service_unavailable"), { error: "sharing.createFailed", keepKey: true }],
  ])("explains a refusal (%#)", async (response, expected) => {
    // GIVEN
    server.use(http.post("*/api/v1/sites/:site_id/shared-links", () => response));

    // WHEN / THEN
    expect(await createSharedLink("site-1", INPUT, "key-2")).toEqual({ ok: false, ...expected });
  });
});

describe("revokeSharedLink", () => {
  it("revokes with the Idempotency-Key", async () => {
    // GIVEN
    let key: string | null = null;
    server.use(
      http.delete("*/api/v1/sites/:site_id/shared-links/:id", ({ request }) => {
        key = request.headers.get("Idempotency-Key");
        return new HttpResponse(null, { status: 204 });
      }),
    );

    // WHEN / THEN
    expect(await revokeSharedLink("site-1", "l-1", "key-3")).toEqual({ ok: true, value: undefined });
    expect(key).toBe("key-3");
  });
});

describe("unlockSharedDashboard", () => {
  beforeEach(() => jar.set.mockReset());

  it("sends the password once without a session and keeps the grant for the link's page only", async () => {
    // GIVEN
    let sent: { body: unknown; authorization: string | null } | undefined;
    server.use(
      http.post("*/api/v1/public/shared-dashboards/view", async ({ request }) => {
        sent = { body: await request.json(), authorization: request.headers.get("Authorization") };
        return HttpResponse.json({ grant: "1798761600.c2lnbmF0dXJl", grant_expires_at: "2027-01-01T00:00:00Z" });
      }),
    );

    // WHEN
    const result = await unlockSharedDashboard(TOKEN, "correct horse battery");

    // THEN
    expect(result).toEqual({ ok: true });
    expect(sent).toEqual({ body: { token: TOKEN, password: "correct horse battery" }, authorization: null });
    expect(jar.set).toHaveBeenCalledWith("om_share_grant", "1798761600.c2lnbmF0dXJl", expect.objectContaining({
      path: `/share/${TOKEN}`,
      httpOnly: true,
      sameSite: "lax",
      expires: new Date("2027-01-01T00:00:00Z"),
    }));
  });

  it("explains a wrong password, too many attempts and an unknown link, and keeps nothing", async () => {
    // GIVEN
    const answers = [problem(403, "forbidden"), problem(429, "rate_limited"), problem(404, "not_found")];
    server.use(http.post("*/api/v1/public/shared-dashboards/view", () => answers.shift()));

    // WHEN / THEN
    expect(await unlockSharedDashboard(TOKEN, "wrong")).toEqual({ ok: false, error: "share.passwordWrong" });
    expect(await unlockSharedDashboard(TOKEN, "again")).toEqual({ ok: false, error: "share.limited" });
    expect(await unlockSharedDashboard(TOKEN, "gone")).toEqual({ ok: false, error: "share.gone" });
    expect(await unlockSharedDashboard("short", "x")).toEqual({ ok: false, error: "share.gone" });
    expect(jar.set).not.toHaveBeenCalled();
  });
});

describe("loadSharedDashboard", () => {
  it("shows the numbers, sending the grant", async () => {
    // GIVEN
    let body: unknown;
    server.use(
      http.post("*/api/v1/public/shared-dashboards/view", async ({ request }) => {
        body = await request.json();
        return HttpResponse.json({ site_name: "example.com" });
      }),
    );

    // WHEN
    const result = await loadSharedDashboard(TOKEN, "7d", "grant-1");

    // THEN
    expect(result).toMatchObject({ state: "ready", dashboard: { site_name: "example.com" } });
    expect(body).toEqual({ token: TOKEN, range: "7d", grant: "grant-1" });
  });

  it("asks for the password of a locked link, and tells an unknown link and too many visits apart", async () => {
    // GIVEN
    const answers = [problem(403, "forbidden"), problem(404, "not_found"), problem(429, "rate_limited")];
    server.use(
      http.post("*/api/v1/public/shared-dashboards/view", () => answers.shift()),
      http.post("*/api/v1/public/shared-dashboards/describe", () =>
        HttpResponse.json({ site_name: "example.com", sections: ["traffic"], password_required: true, expires_at: null }),
      ),
    );

    // WHEN / THEN
    expect(await loadSharedDashboard(TOKEN, "30d", undefined)).toEqual({ state: "password", siteName: "example.com" });
    expect(await loadSharedDashboard(TOKEN, "30d", undefined)).toEqual({ state: "gone" });
    expect(await loadSharedDashboard(TOKEN, "30d", undefined)).toEqual({ state: "limited" });
    expect(await loadSharedDashboard("not a token", "30d", undefined)).toEqual({ state: "gone" });
  });
});

import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import { deleteAccount } from "@/lib/data/account-actions";

const logout = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth/actions", () => ({ logout }));

const problem = (status: number, code: string) =>
  HttpResponse.json(
    { type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, request_id: "test" },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

describe("deleteAccount", () => {
  beforeEach(() => logout.mockReset());

  it("requests the deletion with the Idempotency-Key, then signs the user out", async () => {
    // GIVEN
    let key: string | null = null;
    server.use(
      http.delete("*/api/v1/me", ({ request }) => {
        key = request.headers.get("Idempotency-Key");
        return HttpResponse.json({ id: "request-1", scope: "account", status: "requested" }, { status: 202 });
      }),
    );

    // WHEN
    const result = await deleteAccount("key-1");

    // THEN
    expect(result).toEqual({ ok: true });
    expect(key).toBe("key-1");
    expect(logout).toHaveBeenCalledOnce();
  });

  it("signs out an account that is already being deleted", async () => {
    server.use(http.delete("*/api/v1/me", () => problem(403, "account_disabled")));

    expect(await deleteAccount("key-1")).toEqual({ ok: true });
    expect(logout).toHaveBeenCalledOnce();
  });

  it.each([
    [409, "conflict", "settingsPage.deleteAccountConflict", false],
    [409, "subscription_active", "settingsPage.deleteAccountSubscription", false],
    [409, "idempotency_key_in_use", "websitesPage.stillProcessing", true],
    [503, "service_unavailable", "settingsPage.deleteAccountFailed", true],
  ])("keeps the user signed in when the API answers %i %s", async (status, code, error, keepKey) => {
    server.use(http.delete("*/api/v1/me", () => problem(status, code)));

    expect(await deleteAccount("key-1")).toEqual({ ok: false, error, keepKey });
    expect(logout).not.toHaveBeenCalled();
  });
});

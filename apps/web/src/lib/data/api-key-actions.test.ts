import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import { createApiKey, revokeApiKey, rotateApiKey } from "@/lib/data/api-key-actions";

const revalidatePath = vi.hoisted(() => vi.fn());
vi.mock("next/cache", () => ({ revalidatePath }));

const problem = (status: number, code: string, errors?: { pointer: string; code: string; detail: string }[]) =>
  HttpResponse.json(
    { type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, request_id: "test", errors },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

const invalid = (pointer: string) => problem(422, "validation_failed", [{ pointer, code: "invalid_format", detail: "x" }]);

const KEY = {
  id: "key-1",
  name: "Checkout service",
  prefix: "om_sk_7Hq2LmZ9",
  scopes: ["events:write"],
  created_at: "2026-12-25T09:30:00Z",
  last_used_at: null,
  previous_key_expires_at: null,
};
const SECRET = "om_sk_7Hq2LmZ9aB3cD4eF5gH6iJ7kL8mN9oP0qR1sT2uV";

describe("createApiKey", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("creates a key with the trimmed name and its scopes, without an Idempotency-Key, and returns the secret", async () => {
    // GIVEN
    let sent: { body: unknown; key: string | null; organization: unknown } | undefined;
    server.use(
      http.post("*/api/v1/organizations/:organization_id/api-keys", async ({ request, params }) => {
        sent = { body: await request.json(), key: request.headers.get("Idempotency-Key"), organization: params.organization_id };
        return HttpResponse.json({ api_key: KEY, secret: SECRET }, { status: 201 });
      }),
    );

    // WHEN
    const result = await createApiKey("org-1", "  Checkout service ", ["events:write", "stats:read"]);

    // THEN
    expect(result).toEqual({ ok: true, key: KEY, secret: SECRET });
    expect(sent).toEqual({
      body: { name: "Checkout service", scopes: ["events:write", "stats:read"] },
      key: null,
      organization: "org-1",
    });
    expect(revalidatePath).toHaveBeenCalledWith("/developers");
  });

  it.each([
    [problem(409, "conflict"), { error: "apiKeys.conflict" }],
    [problem(403, "forbidden"), { error: "apiKeys.forbidden" }],
    [invalid("/name"), { error: "apiKeys.nameInvalid", field: "name" }],
    [invalid("/scopes/0"), { error: "apiKeys.scopesInvalid", field: "scopes" }],
    [invalid("/other"), { error: "apiKeys.createFailed" }],
    [problem(500, "internal_error"), { error: "apiKeys.createFailed" }],
  ])("explains a refusal (%#)", async (response, expected) => {
    // GIVEN
    server.use(http.post("*/api/v1/organizations/:organization_id/api-keys", () => response));

    // WHEN
    const result = await createApiKey("org-1", "Checkout", ["events:write"]);

    // THEN
    expect(result).toEqual({ ok: false, ...expected });
    expect(revalidatePath).not.toHaveBeenCalled();
  });
});

describe("rotateApiKey", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("sends the grace period and returns the new secret", async () => {
    // GIVEN
    let sent: { body: unknown; params: unknown } | undefined;
    server.use(
      http.post("*/api/v1/organizations/:organization_id/api-keys/:api_key_id/rotate", async ({ request, params }) => {
        sent = { body: await request.json(), params: { organization_id: params.organization_id, api_key_id: params.api_key_id } };
        return HttpResponse.json({ api_key: KEY, secret: SECRET });
      }),
    );

    // WHEN
    const result = await rotateApiKey("org-1", "key-1", 0);

    // THEN
    expect(result).toEqual({ ok: true, key: KEY, secret: SECRET });
    expect(sent).toEqual({ body: { previous_key_grace_hours: 0 }, params: { organization_id: "org-1", api_key_id: "key-1" } });
    expect(revalidatePath).toHaveBeenCalledWith("/developers");
  });

  it("explains a key that no longer exists", async () => {
    // GIVEN
    server.use(http.post("*/api/v1/organizations/:organization_id/api-keys/:api_key_id/rotate", () => problem(404, "not_found")));

    // WHEN / THEN
    expect(await rotateApiKey("org-1", "key-1", 24)).toEqual({ ok: false, error: "apiKeys.notFound" });
  });
});

describe("revokeApiKey", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("revokes the key with the Idempotency-Key and refreshes the page", async () => {
    // GIVEN
    let sent: { key: string | null; params: unknown } | undefined;
    server.use(
      http.delete("*/api/v1/organizations/:organization_id/api-keys/:api_key_id", ({ request, params }) => {
        sent = { key: request.headers.get("Idempotency-Key"), params: { organization_id: params.organization_id, api_key_id: params.api_key_id } };
        return new HttpResponse(null, { status: 204 });
      }),
    );

    // WHEN
    const result = await revokeApiKey("org-1", "key-1", "revoke-1");

    // THEN
    expect(result).toEqual({ ok: true });
    expect(sent).toEqual({ key: "revoke-1", params: { organization_id: "org-1", api_key_id: "key-1" } });
    expect(revalidatePath).toHaveBeenCalledWith("/developers");
  });

  it("keeps the Idempotency-Key while the first request still runs, and gets a new one after a refusal", async () => {
    // GIVEN
    server.use(http.delete("*/api/v1/organizations/:organization_id/api-keys/:api_key_id", () => problem(409, "idempotency_key_in_use")));
    const inUse = await revokeApiKey("org-1", "key-1", "revoke-1");
    server.use(http.delete("*/api/v1/organizations/:organization_id/api-keys/:api_key_id", () => problem(403, "forbidden")));
    const forbidden = await revokeApiKey("org-1", "key-1", "revoke-1");

    // THEN
    expect(inUse).toEqual({ ok: false, error: "websitesPage.stillProcessing", keepKey: true });
    expect(forbidden).toEqual({ ok: false, error: "apiKeys.forbidden", keepKey: false });
  });
});

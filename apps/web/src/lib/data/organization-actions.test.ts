import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import { cookieJar } from "@/mocks/cookie-jar";
import { createOrganization, deleteOrganization, renameOrganization, selectOrganization } from "@/lib/data/organization-actions";
import { ORGANIZATION_COOKIE } from "@/lib/organization-cookie";

const revalidatePath = vi.hoisted(() => vi.fn());
vi.mock("next/cache", () => ({ revalidatePath }));

const problem = (status: number, code: string) =>
  HttpResponse.json(
    { type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, request_id: "test" },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

// The second organization of the mock seeds.
const SECOND = "0193c2a0-1b2c-7d3e-8f4a-5b6c7d8e9f01";

describe("selectOrganization", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("keeps the choice of one of the user's organizations and refreshes the pages", async () => {
    expect(await selectOrganization(SECOND)).toEqual({ ok: true, value: undefined });
    expect(cookieJar.get(ORGANIZATION_COOKIE)?.value).toBe(SECOND);
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it("refuses an organization the user is not a member of", async () => {
    expect(await selectOrganization("0193ffff-0000-7000-8000-000000000000")).toEqual({
      ok: false,
      error: "organizations.notFound",
      keepKey: false,
    });
    expect(cookieJar.has(ORGANIZATION_COOKIE)).toBe(false);
  });
});

describe("createOrganization", () => {
  it("creates the organization with the Idempotency-Key and shows it", async () => {
    // GIVEN
    let sent: { body: unknown; key: string | null } | undefined;
    server.use(
      http.post("*/api/v1/organizations", async ({ request }) => {
        sent = { body: await request.json(), key: request.headers.get("Idempotency-Key") };
        return HttpResponse.json({ id: SECOND, name: "Client Ltd", role: "owner", created_at: "2026-12-28T12:00:00Z" }, { status: 201 });
      }),
    );

    // WHEN
    const result = await createOrganization("  Client Ltd ", "key-1");

    // THEN
    expect(result).toMatchObject({ ok: true, value: { id: SECOND, role: "owner" } });
    expect(sent).toEqual({ body: { name: "Client Ltd" }, key: "key-1" });
    expect(cookieJar.get(ORGANIZATION_COOKIE)?.value).toBe(SECOND);
  });

  it("checks the name before calling the backend", async () => {
    expect(await createOrganization("   ", "key")).toEqual({
      ok: false,
      error: "organizations.nameInvalid",
      nameField: true,
      keepKey: true,
    });
    expect(await createOrganization("x".repeat(101), "key")).toMatchObject({ ok: false, error: "organizations.nameInvalid" });
  });

  it.each([
    [problem(409, "conflict"), { error: "organizations.limit", keepKey: false }],
    [problem(422, "validation_failed"), { error: "organizations.nameInvalid", nameField: true, keepKey: false }],
    [problem(503, "service_unavailable"), { error: "organizations.createFailed", keepKey: true }],
  ])("explains a refusal (%#)", async (response, expected) => {
    // GIVEN
    server.use(http.post("*/api/v1/organizations", () => response));

    // WHEN / THEN
    expect(await createOrganization("Client Ltd", "key")).toEqual({ ok: false, ...expected });
    expect(cookieJar.has(ORGANIZATION_COOKIE)).toBe(false);
  });
});

describe("renameOrganization", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("sends the trimmed name with the Idempotency-Key and refreshes the pages", async () => {
    // GIVEN
    let sent: { body: unknown; key: string | null } | undefined;
    server.use(
      http.patch(`*/api/v1/organizations/${SECOND}`, async ({ request }) => {
        sent = { body: await request.json(), key: request.headers.get("Idempotency-Key") };
        return HttpResponse.json({ id: SECOND, name: "Client Ltd", role: "owner", require_mfa: false, created_at: "2026-12-28T12:00:00Z" });
      }),
    );

    // WHEN
    const result = await renameOrganization(SECOND, "  Client Ltd ", "key-2");

    // THEN
    expect(result).toMatchObject({ ok: true, value: { id: SECOND, name: "Client Ltd" } });
    expect(sent).toEqual({ body: { name: "Client Ltd" }, key: "key-2" });
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it("checks the name before calling the backend", async () => {
    expect(await renameOrganization(SECOND, "x".repeat(101), "key")).toEqual({
      ok: false,
      error: "organizations.nameInvalid",
      nameField: true,
      keepKey: true,
    });
  });

  it("explains that only an owner may rename the organization", async () => {
    server.use(http.patch(`*/api/v1/organizations/${SECOND}`, () => problem(403, "forbidden")));
    expect(await renameOrganization(SECOND, "Client Ltd", "key")).toEqual({
      ok: false,
      error: "organizations.renameForbidden",
      keepKey: false,
    });
  });
});

describe("deleteOrganization", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("deletes the organization with the Idempotency-Key and forgets it as the chosen one", async () => {
    // GIVEN
    cookieJar.set(ORGANIZATION_COOKIE, SECOND);
    let key: string | null = null;
    server.use(
      http.delete(`*/api/v1/organizations/${SECOND}`, ({ request }) => {
        key = request.headers.get("Idempotency-Key");
        return HttpResponse.json(
          {
            id: "0193ba11-8f90-7ab1-9c2d-3e4f5a6b7c81",
            scope: "organization",
            site_id: null,
            criteria: null,
            status: "requested",
            requested_at: "2026-12-30T12:00:00Z",
            delete_by: "2027-01-06T12:00:00Z",
            completed_at: null,
          },
          { status: 202 },
        );
      }),
    );

    // WHEN
    const result = await deleteOrganization(SECOND, "key-3");

    // THEN
    expect(result).toEqual({ ok: true, value: undefined });
    expect(key).toBe("key-3");
    expect(cookieJar.has(ORGANIZATION_COOKIE)).toBe(false);
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it.each([
    ["conflict", "organizations.deleteOnly"],
    ["subscription_active", "organizations.deleteSubscription"],
  ] as const)("explains a %s refusal", async (code, error) => {
    server.use(http.delete(`*/api/v1/organizations/${SECOND}`, () => problem(409, code)));
    expect(await deleteOrganization(SECOND, "key")).toEqual({ ok: false, error, keepKey: false });
  });
});

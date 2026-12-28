import { beforeEach, describe, expect, it, vi } from "vitest";

const adminApi = vi.fn();
vi.mock("@/lib/api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/api")>()),
  adminApi: (...args: unknown[]) => adminApi(...args),
}));
vi.mock("next/cache", () => ({ revalidatePath: vi.fn() }));

const { createAbuseFlag, createOverride, resolveAbuseFlag, revokeOverride } = await import("@/lib/actions");

const ORGANIZATION = "01936f3e-1b2c-7d4e-8f5a-6b7c8d9e0f10";

function form(values: Record<string, string>): FormData {
  const data = new FormData();
  Object.entries(values).forEach(([name, value]) => data.set(name, value));
  return data;
}

describe("actions", () => {
  beforeEach(() => adminApi.mockReset().mockResolvedValue({ ok: true, data: {} }));

  it("sends a limit override with the reason, and no limit for an empty one", async () => {
    const state = await createOverride(null, form({ organization_id: ORGANIZATION, kind: "limit", feature: "events",
      quantity: "", ends_on: "2027-01-30", reason: "  Ticket 1  " }));

    expect(state).toEqual({ ok: true, message: "Override given." });
    expect(adminApi).toHaveBeenCalledWith("POST", `/internal/admin/v1/organizations/${ORGANIZATION}/overrides`,
      { feature: "events", quantity: null, ends_on: "2027-01-30", reason: "Ticket 1" });
  });

  it("sends a plan override without a quantity", async () => {
    await createOverride(null, form({ organization_id: ORGANIZATION, kind: "plan", plan_id: "growth",
      quantity: "5", ends_on: "2027-01-30", reason: "Trial" }));

    expect(adminApi.mock.calls[0][2]).toEqual({ plan_id: "growth", ends_on: "2027-01-30", reason: "Trial" });
  });

  it("asks for a reason and a valid limit before calling the API", async () => {
    const noReason = await createOverride(null, form({ organization_id: ORGANIZATION, kind: "limit",
      feature: "events", ends_on: "2027-01-30", reason: "x" }));
    const badLimit = await createOverride(null, form({ organization_id: ORGANIZATION, kind: "limit",
      feature: "events", quantity: "-3", ends_on: "2027-01-30", reason: "Ticket" }));
    const noNote = await createAbuseFlag(null, form({ organization_id: ORGANIZATION, category: "spam", note: "" }));

    expect([noReason?.ok, badLimit?.ok, noNote?.ok]).toEqual([false, false, false]);
    expect(adminApi).not.toHaveBeenCalled();
  });

  it("refuses IDs that are not UUIDs", async () => {
    await expect(createAbuseFlag(null, form({ organization_id: "../plans", category: "spam", note: "Spam" })))
      .rejects.toThrow();
    expect(await revokeOverride(null, form({ organization_id: ORGANIZATION, override_id: "x", reason: "Done" })))
      .toEqual({ ok: false, message: "Not an override." });
  });

  it("shows what the API refused", async () => {
    adminApi.mockResolvedValue({ ok: false, problem: { status: 403, code: "forbidden" } });

    const state = await resolveAbuseFlag(null, form({ organization_id: ORGANIZATION,
      flag_id: "01937b20-3d4e-7f5a-8b6c-7d8e9f0a1b20", reason: "Gone" }));

    expect(state).toEqual({ ok: false, message: "Your staff role does not allow this." });
  });
});

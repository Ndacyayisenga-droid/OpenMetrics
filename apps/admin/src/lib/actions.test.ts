import { beforeEach, describe, expect, it, vi } from "vitest";

const adminApi = vi.fn();
vi.mock("@/lib/api", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@/lib/api")>()),
  adminApi: (...args: unknown[]) => adminApi(...args),
}));
vi.mock("next/cache", () => ({ revalidatePath: vi.fn() }));

const { cancelAccountDeletion, createAbuseFlag, createOverride, createSuspension, liftSuspension, resolveAbuseFlag,
  revokeOverride } = await import("@/lib/actions");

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

  it("suspends a site with the reason and the notice, or every site without one", async () => {
    const SITE = "01936f3e-2c3d-7e4f-9a0b-1c2d3e4f5a01";
    const site = await createSuspension(null, form({ organization_id: ORGANIZATION, site_id: SITE,
      reason: " Spam ", notice: " Your site sends spam. ", abuse_flag_id: "" }));
    await createSuspension(null, form({ organization_id: ORGANIZATION, site_id: "", reason: "Fraud",
      notice: "Your account is suspended." }));

    expect(site).toEqual({ ok: true, message: "Suspended. The owners were notified." });
    expect(adminApi.mock.calls[0]).toEqual(["POST", `/internal/admin/v1/organizations/${ORGANIZATION}/suspensions`,
      { site_id: SITE, reason: "Spam", notice: "Your site sends spam.", abuse_flag_id: null }]);
    expect(adminApi.mock.calls[1][2]).toMatchObject({ site_id: null });
  });

  it("asks for a notice and refuses bad IDs before suspending or lifting", async () => {
    const noNotice = await createSuspension(null, form({ organization_id: ORGANIZATION, site_id: "", reason: "Spam",
      notice: "" }));
    const badSite = await createSuspension(null, form({ organization_id: ORGANIZATION, site_id: "../x",
      reason: "Spam", notice: "Spam" }));
    const badLift = await liftSuspension(null, form({ organization_id: ORGANIZATION, suspension_id: "x",
      reason: "Fixed" }));

    expect([noNotice?.ok, badSite?.ok, badLift?.ok]).toEqual([false, false, false]);
    expect(adminApi).not.toHaveBeenCalled();
  });

  it("lifts a suspension with the reason", async () => {
    const ID = "01937c30-4e5f-7a6b-8c7d-8e9f0a1b2c30";
    const state = await liftSuspension(null, form({ organization_id: ORGANIZATION, suspension_id: ID,
      reason: "Fixed" }));

    expect(state).toEqual({ ok: true, message: "Lifted. The owners were notified." });
    expect(adminApi).toHaveBeenCalledWith("POST", `/internal/admin/v1/suspensions/${ID}/lift`, { reason: "Fixed" });
  });
  it("cancels an account deletion with the reason, after checking the ID and the reason", async () => {
    const ID = "01937d40-5f6a-7b8c-9d0e-1f2a3b4c5d40";
    const badId = await cancelAccountDeletion(null, form({ organization_id: ORGANIZATION, request_id: "x",
      reason: "Ticket 4810" }));
    const noReason = await cancelAccountDeletion(null, form({ organization_id: ORGANIZATION, request_id: ID,
      reason: " " }));
    expect([badId?.ok, noReason?.ok]).toEqual([false, false]);
    expect(adminApi).not.toHaveBeenCalled();

    const state = await cancelAccountDeletion(null, form({ organization_id: ORGANIZATION, request_id: ID,
      reason: " Ticket 4810 " }));

    expect(state).toEqual({ ok: true, message: "Deletion cancelled. The account can sign in again." });
    expect(adminApi).toHaveBeenCalledWith("POST", `/internal/admin/v1/account-deletions/${ID}/cancel`,
      { reason: "Ticket 4810" });
  });

  it("explains a cancellation that came too late", async () => {
    adminApi.mockResolvedValue({ ok: false, problem: { status: 409, code: "conflict",
      detail: "The account deletion can no longer be cancelled." } });

    const state = await cancelAccountDeletion(null, form({ organization_id: ORGANIZATION,
      request_id: "01937d40-5f6a-7b8c-9d0e-1f2a3b4c5d40", reason: "Ticket 4810" }));

    expect(state).toEqual({ ok: false, message: "The account deletion can no longer be cancelled." });
  });
});

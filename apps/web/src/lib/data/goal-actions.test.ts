import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import { deleteGoal, saveGoal, type GoalInput } from "@/lib/data/goal-actions";

const revalidatePath = vi.hoisted(() => vi.fn());
vi.mock("next/cache", () => ({ revalidatePath }));

const problem = (status: number, code: string, errors?: { pointer: string; code: string; detail: string }[]) =>
  HttpResponse.json(
    { type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, request_id: "test", errors },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

const invalid = (pointer: string) => problem(422, "validation_failed", [{ pointer, code: "invalid_format", detail: "x" }]);

const pricing: GoalInput = { name: " Saw pricing ", type: "pageview", target: " /pricing* ", countBy: "visits" };
const signup: GoalInput = { name: "Signup", type: "event", target: "signup", countBy: "visitors" };

describe("saveGoal", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("creates a pageview goal with its path and the Idempotency-Key, and refreshes the pages", async () => {
    // GIVEN
    let sent: { body: unknown; key: string | null; site: unknown } | undefined;
    server.use(
      http.post("*/api/v1/sites/:site_id/goals", async ({ request, params }) => {
        sent = { body: await request.json(), key: request.headers.get("Idempotency-Key"), site: params.site_id };
        return HttpResponse.json({}, { status: 201 });
      }),
    );

    // WHEN
    const result = await saveGoal("site-1", null, pricing, "key-1");

    // THEN
    expect(result).toEqual({ ok: true });
    expect(sent).toEqual({
      body: { name: "Saw pricing", type: "pageview", count_by: "visits", path: "/pricing*" },
      key: "key-1",
      site: "site-1",
    });
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it.each([
    ["event", signup],
    ["revenue", { ...signup, type: "revenue" } satisfies GoalInput],
  ])("replaces a goal; an %s goal sends its event name", async (type, input) => {
    // GIVEN
    let sent: { body: unknown; key: string | null; params: unknown } | undefined;
    server.use(
      http.put("*/api/v1/sites/:site_id/goals/:goal_id", async ({ request, params }) => {
        sent = {
          body: await request.json(),
          key: request.headers.get("Idempotency-Key"),
          params: { site_id: params.site_id, goal_id: params.goal_id },
        };
        return HttpResponse.json({});
      }),
    );

    // WHEN
    const result = await saveGoal("site-1", "goal-1", input, "key-2");

    // THEN
    expect(result).toEqual({ ok: true });
    expect(sent).toEqual({
      body: { name: "Signup", type, count_by: "visitors", event_name: "signup" },
      key: "key-2",
      params: { site_id: "site-1", goal_id: "goal-1" },
    });
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it.each([
    [problem(409, "conflict"), { error: "goals.conflict", field: "name", keepKey: false }],
    [problem(403, "forbidden"), { error: "goals.forbidden", keepKey: false }],
    [problem(404, "not_found"), { error: "goals.notFound", keepKey: false }],
    [invalid("/name"), { error: "goals.nameInvalid", field: "name", keepKey: false }],
    [invalid("/path"), { error: "goals.pathInvalid", field: "target", keepKey: false }],
    [invalid("/event_name"), { error: "goals.eventNameInvalid", field: "target", keepKey: false }],
    [invalid("/count_by"), { error: "goals.saveFailed", keepKey: false }],
    [problem(409, "idempotency_key_in_use"), { error: "websitesPage.stillProcessing", keepKey: true }],
    [problem(503, "service_unavailable"), { error: "goals.saveFailed", keepKey: true }],
  ])("explains a refusal (%#)", async (response, expected) => {
    // GIVEN
    server.use(http.post("*/api/v1/sites/:site_id/goals", () => response));

    // WHEN
    const result = await saveGoal("site-1", null, signup, "key-1");

    // THEN
    expect(result).toEqual({ ok: false, ...expected });
    expect(revalidatePath).not.toHaveBeenCalled();
  });
});

describe("deleteGoal", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("deletes the goal of the site with the Idempotency-Key and refreshes the pages", async () => {
    // GIVEN
    let sent: { key: string | null; params: unknown } | undefined;
    server.use(
      http.delete("*/api/v1/sites/:site_id/goals/:goal_id", ({ request, params }) => {
        sent = { key: request.headers.get("Idempotency-Key"), params: { site_id: params.site_id, goal_id: params.goal_id } };
        return new HttpResponse(null, { status: 204 });
      }),
    );

    // WHEN
    const result = await deleteGoal("site-1", "goal-1", "key-3");

    // THEN
    expect(result).toEqual({ ok: true });
    expect(sent).toEqual({ key: "key-3", params: { site_id: "site-1", goal_id: "goal-1" } });
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it.each([
    [problem(404, "not_found"), "goals.notFound", false],
    [problem(403, "forbidden"), "goals.forbidden", false],
    [problem(503, "service_unavailable"), "goals.deleteFailed", true],
  ])("explains a refusal (%#)", async (response, error, keepKey) => {
    // GIVEN
    server.use(http.delete("*/api/v1/sites/:site_id/goals/:goal_id", () => response));

    // WHEN
    const result = await deleteGoal("site-1", "goal-1", "key-3");

    // THEN
    expect(result).toEqual({ ok: false, error, keepKey });
    expect(revalidatePath).not.toHaveBeenCalled();
  });
});

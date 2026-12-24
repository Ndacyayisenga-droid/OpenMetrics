import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import { deleteFunnel, saveFunnel, type FunnelInput } from "@/lib/data/funnel-actions";

const revalidatePath = vi.hoisted(() => vi.fn());
vi.mock("next/cache", () => ({ revalidatePath }));

const problem = (status: number, code: string, errors?: { pointer: string; code: string; detail: string }[]) =>
  HttpResponse.json(
    { type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, request_id: "test", errors },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

const invalid = (pointer: string) => problem(422, "validation_failed", [{ pointer, code: "invalid_format", detail: "x" }]);

const signup: FunnelInput = {
  name: " Signup ",
  steps: [
    { type: "pageview", target: " /pricing* " },
    { type: "event", target: "signup" },
  ],
};

const created = (id: string) => HttpResponse.json({ id, name: "Signup", steps: [], created_at: "2026-12-20T10:00:00Z" }, { status: 201 });

describe("saveFunnel", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("creates a funnel with its steps and the Idempotency-Key, refreshes the pages and returns its ID", async () => {
    // GIVEN
    let sent: { body: unknown; key: string | null; site: unknown } | undefined;
    server.use(
      http.post("*/api/v1/sites/:site_id/funnels", async ({ request, params }) => {
        sent = { body: await request.json(), key: request.headers.get("Idempotency-Key"), site: params.site_id };
        return created("f-new");
      }),
    );

    // WHEN
    const result = await saveFunnel("site-1", null, signup, "key-1");

    // THEN
    expect(result).toEqual({ ok: true, id: "f-new" });
    expect(sent).toEqual({
      body: { name: "Signup", steps: [{ type: "pageview", path: "/pricing*" }, { type: "event", event_name: "signup" }] },
      key: "key-1",
      site: "site-1",
    });
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it("replaces a funnel's name and steps", async () => {
    // GIVEN
    let sent: { body: unknown; params: unknown } | undefined;
    server.use(
      http.put("*/api/v1/sites/:site_id/funnels/:funnel_id", async ({ request, params }) => {
        sent = { body: await request.json(), params: { site: params.site_id, funnel: params.funnel_id } };
        return HttpResponse.json({ id: "f-1", name: "Signup", steps: [], created_at: "2026-12-20T10:00:00Z" });
      }),
    );

    // WHEN
    const result = await saveFunnel("site-1", "f-1", signup, "key-2");

    // THEN
    expect(result).toEqual({ ok: true, id: "f-1" });
    expect(sent?.params).toEqual({ site: "site-1", funnel: "f-1" });
  });

  it.each([
    [problem(409, "conflict"), { error: "funnels.conflict", field: "name", keepKey: false }],
    [problem(403, "forbidden"), { error: "funnels.forbidden", keepKey: false }],
    [problem(404, "not_found"), { error: "funnels.notFound", keepKey: false }],
    [invalid("/name"), { error: "funnels.nameInvalid", field: "name", keepKey: false }],
    [invalid("/steps"), { error: "funnels.stepCount", keepKey: false }],
    [invalid("/steps/0/path"), { error: "goals.pathInvalid", field: 0, keepKey: false }],
    [invalid("/steps/1/event_name"), { error: "goals.eventNameInvalid", field: 1, keepKey: false }],
    [invalid("/steps/1/type"), { error: "funnels.saveFailed", keepKey: false }],
    [problem(409, "idempotency_key_in_use"), { error: "websitesPage.stillProcessing", keepKey: true }],
    [problem(503, "service_unavailable"), { error: "funnels.saveFailed", keepKey: true }],
  ])("explains a refusal (%#)", async (response, expected) => {
    // GIVEN
    server.use(http.post("*/api/v1/sites/:site_id/funnels", () => response));

    // WHEN
    const result = await saveFunnel("site-1", null, signup, "key-1");

    // THEN
    expect(result).toEqual({ ok: false, ...expected });
    expect(revalidatePath).not.toHaveBeenCalled();
  });
});

describe("deleteFunnel", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("deletes the funnel of the site with the Idempotency-Key and refreshes the pages", async () => {
    // GIVEN
    let sent: { key: string | null; params: unknown } | undefined;
    server.use(
      http.delete("*/api/v1/sites/:site_id/funnels/:funnel_id", ({ request, params }) => {
        sent = { key: request.headers.get("Idempotency-Key"), params: { site: params.site_id, funnel: params.funnel_id } };
        return new HttpResponse(null, { status: 204 });
      }),
    );

    // WHEN
    const result = await deleteFunnel("site-1", "f-1", "key-3");

    // THEN
    expect(result).toEqual({ ok: true, id: "f-1" });
    expect(sent).toEqual({ key: "key-3", params: { site: "site-1", funnel: "f-1" } });
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it("explains a refusal", async () => {
    server.use(http.delete("*/api/v1/sites/:site_id/funnels/:funnel_id", () => problem(403, "forbidden")));

    expect(await deleteFunnel("site-1", "f-1", "key-3")).toEqual({ ok: false, error: "funnels.forbidden", keepKey: false });
    expect(revalidatePath).not.toHaveBeenCalled();
  });
});

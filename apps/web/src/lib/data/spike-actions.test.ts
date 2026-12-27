import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import { deleteSpikeDay } from "@/lib/data/spike-actions";

const revalidatePath = vi.hoisted(() => vi.fn());
vi.mock("next/cache", () => ({ revalidatePath }));

const problem = (status: number, code: string) =>
  HttpResponse.json(
    { type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, request_id: "test" },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

describe("deleteSpikeDay", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("requests the deletion of exactly the flagged date with the Idempotency-Key and refreshes the pages", async () => {
    // GIVEN
    let sent: { body: unknown; key: string | null; site: unknown } | undefined;
    server.use(
      http.post("*/api/v1/sites/:site_id/deletion-requests", async ({ request, params }) => {
        sent = { body: await request.json(), key: request.headers.get("Idempotency-Key"), site: params.site_id };
        return HttpResponse.json({}, { status: 202 });
      }),
    );

    // WHEN
    const result = await deleteSpikeDay("site-1", "staging", "2026-12-19", "key-1");

    // THEN
    expect(result).toEqual({ ok: true });
    expect(sent).toEqual({
      body: { environment: "staging", from: "2026-12-19", to: "2026-12-19" },
      key: "key-1",
      site: "site-1",
    });
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it.each([
    [problem(403, "forbidden"), "spikes.deleteForbidden", false],
    [problem(409, "conflict"), "spikes.deleteConflict", false],
    [problem(404, "not_found"), "spikes.deleteNotFound", false],
    [problem(409, "idempotency_key_in_use"), "websitesPage.stillProcessing", true],
    [problem(503, "service_unavailable"), "spikes.deleteFailed", true],
  ])("explains a refusal (%#)", async (response, error, keepKey) => {
    // GIVEN
    server.use(http.post("*/api/v1/sites/:site_id/deletion-requests", () => response));

    // WHEN
    const result = await deleteSpikeDay("site-1", "production", "2026-12-19", "key-1");

    // THEN
    expect(result).toEqual({ ok: false, error, keepKey });
    expect(revalidatePath).not.toHaveBeenCalled();
  });
});

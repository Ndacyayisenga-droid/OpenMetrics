import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import { deleteSegment, saveSegment } from "@/lib/data/segment-actions";

const revalidatePath = vi.hoisted(() => vi.fn());
vi.mock("next/cache", () => ({ revalidatePath }));

const problem = (status: number, code: string, errors?: { pointer: string; code: string; detail: string }[]) =>
  HttpResponse.json(
    { type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, request_id: "test", errors },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

describe("saveSegment", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("sends the name and filters with the Idempotency-Key and refreshes the pages", async () => {
    // GIVEN
    let sent: { body: unknown; key: string | null; site: unknown } | undefined;
    server.use(
      http.post("*/api/v1/sites/:site_id/segments", async ({ request, params }) => {
        sent = { body: await request.json(), key: request.headers.get("Idempotency-Key"), site: params.site_id };
        return HttpResponse.json({}, { status: 201 });
      }),
    );

    // WHEN
    const result = await saveSegment("site-1", "Germany", ["country:is:DE", "page:contains:/docs"], "key-1");

    // THEN
    expect(result).toEqual({ ok: true });
    expect(sent).toEqual({
      body: { name: "Germany", filters: ["country:is:DE", "page:contains:/docs"] },
      key: "key-1",
      site: "site-1",
    });
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it.each([
    [problem(409, "conflict"), "segments.conflict", false],
    [problem(422, "validation_failed", [{ pointer: "/name", code: "invalid_format", detail: "x" }]), "segments.nameInvalid", false],
    [problem(422, "validation_failed", [{ pointer: "/filters/0", code: "invalid_format", detail: "x" }]), "segments.saveFailed", false],
    [problem(409, "idempotency_key_in_use"), "websitesPage.stillProcessing", true],
    [problem(503, "service_unavailable"), "segments.saveFailed", true],
  ])("explains a refusal (%#)", async (response, error, keepKey) => {
    // GIVEN
    server.use(http.post("*/api/v1/sites/:site_id/segments", () => response));

    // WHEN
    const result = await saveSegment("site-1", "Germany", ["country:is:DE"], "key-1");

    // THEN
    expect(result).toEqual({ ok: false, error, keepKey });
    expect(revalidatePath).not.toHaveBeenCalled();
  });
});

describe("deleteSegment", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("deletes the segment of the site with the Idempotency-Key and refreshes the pages", async () => {
    // GIVEN
    let sent: { key: string | null; params: unknown } | undefined;
    server.use(
      http.delete("*/api/v1/sites/:site_id/segments/:segment_id", ({ request, params }) => {
        sent = { key: request.headers.get("Idempotency-Key"), params: { site: params.site_id, segment: params.segment_id } };
        return new HttpResponse(null, { status: 204 });
      }),
    );

    // WHEN
    const result = await deleteSegment("site-1", "segment-1", "key-2");

    // THEN
    expect(result).toEqual({ ok: true });
    expect(sent).toEqual({ key: "key-2", params: { site: "site-1", segment: "segment-1" } });
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it.each([
    [problem(403, "forbidden"), "segments.forbidden"],
    [problem(404, "not_found"), "segments.notFound"],
  ])("explains a refusal (%#)", async (response, error) => {
    server.use(http.delete("*/api/v1/sites/:site_id/segments/:segment_id", () => response));

    expect(await deleteSegment("site-1", "segment-1", "key-2")).toEqual({ ok: false, error, keepKey: false });
  });
});

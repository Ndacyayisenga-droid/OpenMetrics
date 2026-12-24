import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import { addAnnotation, changeAnnotation, deleteAnnotation } from "@/lib/data/annotation-actions";

const revalidatePath = vi.hoisted(() => vi.fn());
vi.mock("next/cache", () => ({ revalidatePath }));

const problem = (status: number, code: string, errors?: { pointer: string; code: string; detail: string }[]) =>
  HttpResponse.json(
    { type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, request_id: "test", errors },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

const invalid = (pointer: string) => problem(422, "validation_failed", [{ pointer, code: "invalid_format", detail: "x" }]);

describe("addAnnotation", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("sends the date and text with the Idempotency-Key and refreshes the pages", async () => {
    // GIVEN
    let sent: { body: unknown; key: string | null; site: unknown } | undefined;
    server.use(
      http.post("*/api/v1/sites/:site_id/annotations", async ({ request, params }) => {
        sent = { body: await request.json(), key: request.headers.get("Idempotency-Key"), site: params.site_id };
        return HttpResponse.json({}, { status: 201 });
      }),
    );

    // WHEN
    const result = await addAnnotation("site-1", "2026-12-09", "Release", "key-1");

    // THEN
    expect(result).toEqual({ ok: true });
    expect(sent).toEqual({ body: { date: "2026-12-09", text: "Release" }, key: "key-1", site: "site-1" });
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it.each([
    [problem(409, "conflict"), "annotations.conflict", false],
    [invalid("/date"), "annotations.dateInvalid", false],
    [invalid("/text"), "annotations.textInvalid", false],
    [invalid(""), "annotations.addFailed", false],
    [problem(409, "idempotency_key_in_use"), "websitesPage.stillProcessing", true],
    [problem(503, "service_unavailable"), "annotations.addFailed", true],
  ])("explains a refusal (%#)", async (response, error, keepKey) => {
    // GIVEN
    server.use(http.post("*/api/v1/sites/:site_id/annotations", () => response));

    // WHEN
    const result = await addAnnotation("site-1", "2026-12-09", "Release", "key-1");

    // THEN
    expect(result).toEqual({ ok: false, error, keepKey });
    expect(revalidatePath).not.toHaveBeenCalled();
  });
});

describe("changeAnnotation", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("sends the date and text of the annotation with the Idempotency-Key and refreshes the pages", async () => {
    // GIVEN
    let sent: { body: unknown; key: string | null; params: unknown } | undefined;
    server.use(
      http.patch("*/api/v1/sites/:site_id/annotations/:annotation_id", async ({ request, params }) => {
        sent = {
          body: await request.json(),
          key: request.headers.get("Idempotency-Key"),
          params: { site: params.site_id, annotation: params.annotation_id },
        };
        return HttpResponse.json({});
      }),
    );

    // WHEN
    const result = await changeAnnotation("site-1", "annotation-1", "2026-12-10", "Release 2", "key-3");

    // THEN
    expect(result).toEqual({ ok: true });
    expect(sent).toEqual({
      body: { date: "2026-12-10", text: "Release 2" },
      key: "key-3",
      params: { site: "site-1", annotation: "annotation-1" },
    });
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it.each([
    [problem(403, "forbidden"), "annotations.forbidden", false],
    [problem(404, "not_found"), "annotations.notFound", false],
    [problem(503, "service_unavailable"), "annotations.changeFailed", true],
  ])("explains a refusal (%#)", async (response, error, keepKey) => {
    // GIVEN
    server.use(http.patch("*/api/v1/sites/:site_id/annotations/:annotation_id", () => response));

    // WHEN
    const result = await changeAnnotation("site-1", "annotation-1", "2026-12-10", "Release 2", "key-3");

    // THEN
    expect(result).toEqual({ ok: false, error, keepKey });
  });
});

describe("deleteAnnotation", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("deletes the annotation of the site with the Idempotency-Key and refreshes the pages", async () => {
    // GIVEN
    let sent: { key: string | null; params: unknown } | undefined;
    server.use(
      http.delete("*/api/v1/sites/:site_id/annotations/:annotation_id", ({ request, params }) => {
        sent = { key: request.headers.get("Idempotency-Key"), params: { site: params.site_id, annotation: params.annotation_id } };
        return new HttpResponse(null, { status: 204 });
      }),
    );

    // WHEN
    const result = await deleteAnnotation("site-1", "annotation-1", "key-2");

    // THEN
    expect(result).toEqual({ ok: true });
    expect(sent).toEqual({ key: "key-2", params: { site: "site-1", annotation: "annotation-1" } });
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it("explains that viewers delete only their own", async () => {
    // GIVEN
    server.use(http.delete("*/api/v1/sites/:site_id/annotations/:annotation_id", () => problem(403, "forbidden")));

    // WHEN
    const result = await deleteAnnotation("site-1", "annotation-1", "key-2");

    // THEN
    expect(result).toEqual({ ok: false, error: "annotations.forbidden", keepKey: false });
  });
});

import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import { deleteReport, previewReport, saveReport } from "@/lib/data/report-actions";
import type { ReportDefinition } from "@/lib/reports";

const revalidatePath = vi.hoisted(() => vi.fn());
vi.mock("next/cache", () => ({ revalidatePath }));

const problem = (status: number, code: string, errors?: { pointer: string; code: string; detail: string }[]) =>
  HttpResponse.json(
    { type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, request_id: "test", errors },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

const DEFINITION: ReportDefinition = {
  type: "breakdown",
  dimension: "country",
  metrics: ["visitors"],
  filters: [],
  range: { preset: "30d" },
  limit: 10,
  chart: "bar",
};

const report = (id: string) => ({
  id,
  name: "By country",
  definition: DEFINITION,
  editable: true,
  created_at: "2026-12-27T10:00:00Z",
  updated_at: "2026-12-27T10:00:00Z",
});

describe("saveReport", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("saves a report with its trimmed name and the Idempotency-Key, and refreshes the pages", async () => {
    // GIVEN
    let sent: { body: unknown; key: string | null; site: unknown } | undefined;
    server.use(
      http.post("*/api/v1/sites/:site_id/reports", async ({ request, params }) => {
        sent = { body: await request.json(), key: request.headers.get("Idempotency-Key"), site: params.site_id };
        return HttpResponse.json(report("r-new"), { status: 201 });
      }),
    );

    // WHEN
    const result = await saveReport("site-1", null, " By country ", DEFINITION, "key-1");

    // THEN
    expect(result).toEqual({ ok: true, report: report("r-new") });
    expect(sent).toEqual({ body: { name: "By country", definition: DEFINITION }, key: "key-1", site: "site-1" });
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it("replaces a saved report", async () => {
    // GIVEN
    let path: unknown;
    server.use(
      http.put("*/api/v1/sites/:site_id/reports/:report_id", ({ params }) => {
        path = params.report_id;
        return HttpResponse.json(report("r-1"));
      }),
    );

    // WHEN
    const result = await saveReport("site-1", "r-1", "Renamed", DEFINITION, "key-2");

    // THEN
    expect(result.ok).toBe(true);
    expect(path).toBe("r-1");
  });

  it.each([
    [problem(409, "conflict"), { error: "customReports.conflict", nameField: true, keepKey: false }],
    [problem(403, "forbidden"), { error: "customReports.forbidden", keepKey: false }],
    [problem(404, "not_found"), { error: "customReports.notFound", keepKey: false }],
    [
      problem(422, "validation_failed", [{ pointer: "/name", code: "invalid_format", detail: "x" }]),
      { error: "customReports.nameInvalid", nameField: true, keepKey: false },
    ],
    [
      problem(422, "validation_failed", [{ pointer: "/definition/metrics/0", code: "out_of_range", detail: "x" }]),
      { error: "customReports.invalid", keepKey: false },
    ],
    [problem(503, "service_unavailable"), { error: "customReports.saveFailed", keepKey: true }],
  ])("maps a refusal to a message (%#)", async (response, expected) => {
    // GIVEN
    server.use(http.post("*/api/v1/sites/:site_id/reports", () => response));

    // WHEN
    const result = await saveReport("site-1", null, "Name", DEFINITION, "key");

    // THEN
    expect(result).toEqual({ ok: false, ...expected });
    expect(revalidatePath).not.toHaveBeenCalled();
  });
});

describe("deleteReport", () => {
  it("deletes a report with the Idempotency-Key", async () => {
    // GIVEN
    let key: string | null = null;
    server.use(
      http.delete("*/api/v1/sites/:site_id/reports/:report_id", ({ request }) => {
        key = request.headers.get("Idempotency-Key");
        return new HttpResponse(null, { status: 204 });
      }),
    );

    // WHEN
    const result = await deleteReport("site-1", "r-1", "key-3");

    // THEN
    expect(result).toEqual({ ok: true, report: null });
    expect(key).toBe("key-3");
  });
});

describe("previewReport", () => {
  it("sends the definition with a new key each time and returns the numbers", async () => {
    // GIVEN
    const keys: (string | null)[] = [];
    let body: unknown;
    server.use(
      http.post("*/api/v1/sites/:site_id/stats/report-preview", async ({ request }) => {
        keys.push(request.headers.get("Idempotency-Key"));
        body = await request.json();
        return HttpResponse.json({ definition: DEFINITION });
      }),
    );

    // WHEN
    const first = await previewReport("site-1", DEFINITION);
    await previewReport("site-1", DEFINITION);

    // THEN
    expect(first).toEqual({ ok: true, results: { definition: DEFINITION } });
    expect(body).toEqual(DEFINITION);
    expect(keys[0]).not.toBe(keys[1]);
  });

  it.each([
    [problem(422, "query_too_expensive"), "customReports.tooExpensive"],
    [problem(422, "validation_failed", [{ pointer: "/range/from", code: "out_of_range", detail: "x" }]), "customReports.invalid"],
    [problem(500, "internal_error"), "customReports.previewFailed"],
  ])("maps a refusal to a message (%#)", async (response, error) => {
    // GIVEN
    server.use(http.post("*/api/v1/sites/:site_id/stats/report-preview", () => response));

    // WHEN / THEN
    expect(await previewReport("site-1", DEFINITION)).toEqual({ ok: false, error });
  });
});

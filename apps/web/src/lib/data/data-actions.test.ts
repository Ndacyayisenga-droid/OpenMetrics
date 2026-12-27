import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import {
  cancelExport,
  cancelImport,
  createImport,
  deleteExportSchedule,
  requestDeletion,
  requestExport,
  scheduleExport,
  startImport,
} from "@/lib/data/data-actions";

const revalidatePath = vi.hoisted(() => vi.fn());
vi.mock("next/cache", () => ({ revalidatePath }));

const problem = (status: number, code: string) =>
  HttpResponse.json(
    { type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, request_id: "test" },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

interface Sent {
  method: string;
  path: string;
  body: unknown;
  key: string | null;
}

/** Records the requests to a path pattern, answering with `response`. */
function record(method: "post" | "delete", path: string, response: () => Response): Sent[] {
  const sent: Sent[] = [];
  server.use(
    http[method](path, async ({ request }) => {
      const text = await request.text();
      sent.push({
        method: request.method,
        path: new URL(request.url).pathname,
        body: text ? JSON.parse(text) : undefined,
        key: request.headers.get("Idempotency-Key"),
      });
      return response();
    }),
  );
  return sent;
}

describe("data actions", () => {
  beforeEach(() => revalidatePath.mockReset());

  it.each([
    [
      "requestExport",
      () => requestExport("s1", { dataset: "events", format: "csv", from: "2026-12-01", to: "2026-12-02" }, "k1"),
      "post",
      "/api/v1/sites/s1/exports",
      { dataset: "events", format: "csv", from: "2026-12-01", to: "2026-12-02" },
    ],
    ["cancelExport", () => cancelExport("e1", "k1"), "delete", "/api/v1/exports/e1", undefined],
    [
      "scheduleExport",
      () => scheduleExport("s1", { dataset: "sessions", format: "parquet", frequency: "weekly", environment: "staging" }, "k1"),
      "post",
      "/api/v1/sites/s1/export-schedules",
      { dataset: "sessions", format: "parquet", frequency: "weekly", environment: "staging" },
    ],
    ["deleteExportSchedule", () => deleteExportSchedule("x1", "k1"), "delete", "/api/v1/export-schedules/x1", undefined],
    ["startImport", () => startImport("i1", "k1"), "post", "/api/v1/imports/i1/start", undefined],
    ["cancelImport", () => cancelImport("i1", "k1"), "delete", "/api/v1/imports/i1", undefined],
    [
      "requestDeletion",
      () => requestDeletion("s1", { event_name: "signup", property: { path: "plan", value: "pro" } }, "k1"),
      "post",
      "/api/v1/sites/s1/deletion-requests",
      { event_name: "signup", property: { path: "plan", value: "pro" } },
    ],
  ] as const)("%s sends the write with its Idempotency-Key and refreshes the pages", async (_, action, method, path, body) => {
    // GIVEN
    const sent = record(method, `*${path}`, () => HttpResponse.json({}, { status: 200 }));

    // WHEN
    const result = await action();

    // THEN
    expect(result).toEqual({ ok: true });
    expect(sent).toEqual([{ method: method.toUpperCase(), path, body, key: "k1" }]);
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it("createImport returns the new import's upload link", async () => {
    // GIVEN
    const sent = record("post", "*/api/v1/sites/s1/imports", () =>
      HttpResponse.json({ id: "i1", upload_url: "https://storage.example.com/upload" }, { status: 201 }),
    );

    // WHEN
    const result = await createImport("s1", { source: "csv", file_name: "a.csv", size_bytes: 10 }, "k1");

    // THEN
    expect(result).toEqual({ ok: true, value: { importId: "i1", uploadUrl: "https://storage.example.com/upload" } });
    expect(sent[0]).toMatchObject({ body: { source: "csv", file_name: "a.csv", size_bytes: 10 }, key: "k1" });
  });

  it.each([
    [problem(403, "forbidden"), "dataSettings.forbidden", false],
    [problem(404, "not_found"), "dataSettings.notFound", false],
    [problem(409, "conflict"), "dataImports.conflict", false],
    [problem(422, "validation_failed"), "dataImports.invalid", false],
    [problem(409, "idempotency_key_in_use"), "websitesPage.stillProcessing", true],
    [problem(503, "service_unavailable"), "dataImports.failed", true],
  ])("createImport explains a refusal (%#)", async (response, error, keepKey) => {
    // GIVEN
    server.use(http.post("*/api/v1/sites/:site_id/imports", () => response));

    // WHEN
    const result = await createImport("s1", { source: "ga4", file_name: "a.json", size_bytes: 10 }, "k1");

    // THEN
    expect(result).toEqual({ ok: false, error, keepKey });
    expect(revalidatePath).not.toHaveBeenCalled();
  });

  it.each([
    ["requestExport", () => requestExport("s1", { dataset: "events", format: "csv", from: "2026-12-01", to: "2026-12-01" }, "k"), "post", "*/api/v1/sites/:id/exports", "dataExports.conflict"],
    ["scheduleExport", () => scheduleExport("s1", { dataset: "events", format: "csv", frequency: "daily" }, "k"), "post", "*/api/v1/sites/:id/export-schedules", "dataSchedules.conflict"],
    ["startImport", () => startImport("i1", "k"), "post", "*/api/v1/imports/:id/start", "dataImports.startConflict"],
    ["cancelImport", () => cancelImport("i1", "k"), "delete", "*/api/v1/imports/:id", "dataImports.cancelConflict"],
    ["requestDeletion", () => requestDeletion("s1", { environment: "production" }, "k"), "post", "*/api/v1/sites/:id/deletion-requests", "dataDeletions.conflict"],
  ] as const)("%s explains its own 409 conflict", async (_, action, method, path, error) => {
    // GIVEN
    server.use(http[method](path, () => problem(409, "conflict")));

    // WHEN
    const result = await action();

    // THEN
    expect(result).toEqual({ ok: false, error, keepKey: false });
  });
});

import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { server } from "@/mocks/node";
import { firstAuditPage, loadAuditRecords } from "@/lib/data/audit-actions";

const problem = (status: number, code: string) =>
  HttpResponse.json(
    { type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, request_id: "test" },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

describe("loadAuditRecords", () => {
  it("asks for whole UTC days, the last one included, with the group and the cursor", async () => {
    // GIVEN
    let query: URLSearchParams | undefined;
    server.use(
      http.get("*/api/v1/organizations/:organization_id/audit-log", ({ request }) => {
        query = new URL(request.url).searchParams;
        return HttpResponse.json({ data: [], next_cursor: null });
      }),
    );

    // WHEN
    const result = await loadAuditRecords("o1", { group: "export", from: "2026-12-01", to: "2026-12-31" }, "c1");

    // THEN
    expect(result).toEqual({ ok: true, page: { data: [], next_cursor: null } });
    expect(Object.fromEntries(query ?? [])).toEqual({
      limit: "50",
      action: "export",
      from: "2026-12-01T00:00:00Z",
      to: "2027-01-01T00:00:00Z",
      cursor: "c1",
    });
  });

  it.each([
    [problem(403, "forbidden"), "auditLog.forbidden"],
    [problem(422, "validation_failed"), "auditLog.invalid"],
    [problem(503, "service_unavailable"), "auditLog.loadFailed"],
  ])("explains a refusal (%#)", async (response, error) => {
    server.use(http.get("*/api/v1/organizations/:organization_id/audit-log", () => response));

    expect(await loadAuditRecords("o1", {})).toEqual({ ok: false, error });
    expect(await firstAuditPage("o1")).toBeNull();
  });
});

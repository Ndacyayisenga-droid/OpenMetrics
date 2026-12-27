import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import { deleteReportSchedule, saveReportSchedule } from "@/lib/data/report-schedule-actions";
import { confirmReportEmails, unsubscribeReportEmails } from "@/lib/data/report-email-actions";

const revalidatePath = vi.hoisted(() => vi.fn());
vi.mock("next/cache", () => ({ revalidatePath }));

const problem = (status: number, code: string, errors?: { pointer: string; code: string; detail: string }[]) =>
  HttpResponse.json(
    { type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, request_id: "test", errors },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

const INPUT = { standard_report: "overview" as const, report_id: null, frequency: "weekly" as const, recipients: ["ana@example.com"] };
const TOKEN = "abcdefghijklmnopqrstuvwxyz0123456789_-ABCDE";

describe("saveReportSchedule", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("creates a schedule with the Idempotency-Key and refreshes the pages", async () => {
    // GIVEN
    let sent: { body: unknown; key: string | null; site: unknown } | undefined;
    server.use(
      http.post("*/api/v1/sites/:site_id/report-schedules", async ({ request, params }) => {
        sent = { body: await request.json(), key: request.headers.get("Idempotency-Key"), site: params.site_id };
        return HttpResponse.json({}, { status: 201 });
      }),
    );

    // WHEN
    const result = await saveReportSchedule("site-1", null, INPUT, "key-1");

    // THEN
    expect(result).toEqual({ ok: true });
    expect(sent).toEqual({ body: INPUT, key: "key-1", site: "site-1" });
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it("replaces a schedule", async () => {
    // GIVEN
    let path: unknown;
    server.use(
      http.put("*/api/v1/sites/:site_id/report-schedules/:id", ({ params }) => {
        path = params;
        return HttpResponse.json({});
      }),
    );

    // WHEN
    const result = await saveReportSchedule("site-1", "s-1", INPUT, "key-2");

    // THEN
    expect(result).toEqual({ ok: true });
    expect(path).toMatchObject({ site_id: "site-1", id: "s-1" });
  });

  it.each([
    [problem(422, "validation_failed", [{ pointer: "/recipients/0", code: "invalid_format", detail: "x" }]), { error: "reportSchedules.recipientsInvalid", recipientsField: true, keepKey: false }],
    [problem(422, "validation_failed", [{ pointer: "/report_id", code: "out_of_range", detail: "x" }]), { error: "reportSchedules.reportGone", keepKey: false }],
    [problem(409, "conflict"), { error: "reportSchedules.limit", keepKey: false }],
    [problem(403, "forbidden"), { error: "reportSchedules.forbidden", keepKey: false }],
    [problem(404, "not_found"), { error: "reportSchedules.notFound", keepKey: false }],
    [problem(503, "service_unavailable"), { error: "reportSchedules.saveFailed", keepKey: true }],
  ])("explains a refusal (%#)", async (response, expected) => {
    // GIVEN
    server.use(http.post("*/api/v1/sites/:site_id/report-schedules", () => response));

    // WHEN
    const result = await saveReportSchedule("site-1", null, INPUT, "key-3");

    // THEN
    expect(result).toEqual({ ok: false, ...expected });
    expect(revalidatePath).not.toHaveBeenCalled();
  });
});

describe("deleteReportSchedule", () => {
  it("deletes with the Idempotency-Key", async () => {
    // GIVEN
    let key: string | null = null;
    server.use(
      http.delete("*/api/v1/sites/:site_id/report-schedules/:id", ({ request }) => {
        key = request.headers.get("Idempotency-Key");
        return new HttpResponse(null, { status: 204 });
      }),
    );

    // WHEN
    const result = await deleteReportSchedule("site-1", "s-1", "key-4");

    // THEN
    expect(result).toEqual({ ok: true });
    expect(key).toBe("key-4");
  });
});

describe("the report email links", () => {
  it("confirms and unsubscribes with the token, without an access token", async () => {
    // GIVEN
    const calls: { path: string; body: unknown; authorization: string | null }[] = [];
    const answer = (status: "active" | "unsubscribed") => async ({ request }: { request: Request }) => {
      calls.push({ path: new URL(request.url).pathname, body: await request.json(), authorization: request.headers.get("Authorization") });
      return HttpResponse.json({ email: "partner@example.org", site_name: "example.com", report_name: "Overview", frequency: "weekly", status });
    };
    server.use(
      http.post("*/api/v1/public/report-emails/confirm", answer("active")),
      http.post("*/api/v1/public/report-emails/unsubscribe", answer("unsubscribed")),
    );

    // WHEN
    const confirmed = await confirmReportEmails(TOKEN);
    const unsubscribed = await unsubscribeReportEmails(TOKEN);

    // THEN
    expect(confirmed).toMatchObject({ ok: true, subscription: { status: "active" } });
    expect(unsubscribed).toMatchObject({ ok: true, subscription: { status: "unsubscribed" } });
    expect(calls).toEqual([
      { path: "/api/v1/public/report-emails/confirm", body: { token: TOKEN }, authorization: null },
      { path: "/api/v1/public/report-emails/unsubscribe", body: { token: TOKEN }, authorization: null },
    ]);
  });

  it("sends no malformed token, and explains an unknown link and a failure", async () => {
    // GIVEN
    let called = false;
    server.use(
      http.post("*/api/v1/public/report-emails/confirm", () => {
        called = true;
        return problem(404, "not_found");
      }),
      http.post("*/api/v1/public/report-emails/unsubscribe", () => problem(503, "service_unavailable")),
    );

    // WHEN / THEN
    expect(await confirmReportEmails("short")).toEqual({ ok: false, error: "reportEmails.unknownLink" });
    expect(called).toBe(false);
    expect(await confirmReportEmails(TOKEN)).toEqual({ ok: false, error: "reportEmails.unknownLink" });
    expect(await unsubscribeReportEmails(TOKEN)).toEqual({ ok: false, error: "reportEmails.failed" });
  });
});

import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { server } from "@/mocks/node";
import { acceptTerms } from "@/lib/data/terms-actions";

const problem = (status: number, code: string) =>
  HttpResponse.json(
    { type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, request_id: "test" },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

describe("acceptTerms", () => {
  it("records the version shown", async () => {
    // GIVEN
    let body: unknown = null;
    server.use(
      http.post("*/api/v1/me/terms", async ({ request }) => {
        body = await request.json();
        return HttpResponse.json({});
      }),
    );

    // WHEN / THEN
    expect(await acceptTerms("2027-01-15")).toEqual({ ok: true });
    expect(body).toEqual({ version: "2027-01-15" });
  });

  it("explains an outdated version", async () => {
    server.use(http.post("*/api/v1/me/terms", () => problem(409, "conflict")));

    expect(await acceptTerms("2026-06-01")).toEqual({ ok: false, error: "terms.outdated" });
  });

  it("reports other failures", async () => {
    server.use(http.post("*/api/v1/me/terms", () => problem(503, "service_unavailable")));

    expect(await acceptTerms("2027-01-15")).toEqual({ ok: false, error: "terms.failed" });
  });

  it("refuses an empty or overlong version without calling the backend", async () => {
    let called = false;
    server.use(
      http.post("*/api/v1/me/terms", () => {
        called = true;
        return HttpResponse.json({});
      }),
    );

    expect(await acceptTerms(" ")).toEqual({ ok: false, error: "terms.failed" });
    expect(await acceptTerms("x".repeat(41))).toEqual({ ok: false, error: "terms.failed" });
    expect(called).toBe(false);
  });
});

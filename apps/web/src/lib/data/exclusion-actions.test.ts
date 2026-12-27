import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import { updateExclusions } from "@/lib/data/exclusion-actions";

const revalidatePath = vi.hoisted(() => vi.fn());
vi.mock("next/cache", () => ({ revalidatePath }));

const problem = (status: number, code: string, errors?: { pointer: string; code: string; detail: string }[]) =>
  HttpResponse.json(
    { type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, request_id: "test", errors },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

const invalid = (...pointers: string[]) =>
  problem(422, "validation_failed", pointers.map((pointer) => ({ pointer, code: "invalid_format", detail: "x" })));

describe("updateExclusions", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("sends the changed lists with the Idempotency-Key and returns them as stored", async () => {
    // GIVEN
    let sent: { body: unknown; key: string | null; site: unknown } | undefined;
    server.use(
      http.patch("*/api/v1/sites/:site_id/privacy", async ({ request, params }) => {
        sent = { body: await request.json(), key: request.headers.get("Idempotency-Key"), site: params.site_id };
        return HttpResponse.json({ excluded_paths: ["/admin/**"], excluded_ip_ranges: ["10.0.0.0/8"] });
      }),
    );

    // WHEN
    const result = await updateExclusions("site-1", { excluded_ip_ranges: ["10.1.2.3/8"] }, "key-1");

    // THEN
    expect(result).toEqual({ ok: true, paths: ["/admin/**"], ranges: ["10.0.0.0/8"] });
    expect(sent).toEqual({ body: { excluded_ip_ranges: ["10.1.2.3/8"] }, key: "key-1", site: "site-1" });
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it.each([
    [invalid("/excluded_paths/1", "/excluded_ip_ranges/0", "/excluded_ip_ranges/2"), { paths: [1], ranges: [0, 2] }, undefined, false],
    [invalid(""), { paths: [], ranges: [] }, "exclusions.invalid", false],
    [problem(403, "forbidden"), { paths: [], ranges: [] }, "siteSettings.forbidden", false],
    [problem(404, "not_found"), { paths: [], ranges: [] }, "siteSettings.notFound", false],
    [problem(409, "idempotency_key_in_use"), { paths: [], ranges: [] }, "websitesPage.stillProcessing", true],
    [problem(503, "service_unavailable"), { paths: [], ranges: [] }, "exclusions.saveFailed", true],
  ])("explains a refusal (%#)", async (response, invalidEntries, error, keepKey) => {
    // GIVEN
    server.use(http.patch("*/api/v1/sites/:site_id/privacy", () => response));

    // WHEN
    const result = await updateExclusions("site-1", { excluded_paths: ["/a", "b"] }, "key-1");

    // THEN
    expect(result).toEqual({ ok: false, invalid: invalidEntries, ...(error ? { error } : {}), keepKey });
    expect(revalidatePath).not.toHaveBeenCalled();
  });
});

import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import { updateExclusions, updateLocationPrecision, updateRespectDnt } from "@/lib/data/exclusion-actions";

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

describe("updateRespectDnt", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("sends only respect_dnt with the Idempotency-Key and returns the setting as stored", async () => {
    // GIVEN
    let sent: { body: unknown; key: string | null } | undefined;
    server.use(
      http.patch("*/api/v1/sites/:site_id/privacy", async ({ request }) => {
        sent = { body: await request.json(), key: request.headers.get("Idempotency-Key") };
        return HttpResponse.json({ excluded_paths: [], excluded_ip_ranges: [], respect_dnt: true });
      }),
    );

    // WHEN
    const result = await updateRespectDnt("site-1", true, "key-2");

    // THEN
    expect(result).toEqual({ ok: true, respectDnt: true });
    expect(sent).toEqual({ body: { respect_dnt: true }, key: "key-2" });
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it.each([
    [problem(403, "forbidden"), "siteSettings.forbidden", false],
    [problem(409, "idempotency_key_in_use"), "websitesPage.stillProcessing", true],
    [problem(503, "service_unavailable"), "dnt.saveFailed", true],
  ])("explains a refusal (%#)", async (response, error, keepKey) => {
    // GIVEN
    server.use(http.patch("*/api/v1/sites/:site_id/privacy", () => response));

    // WHEN
    const result = await updateRespectDnt("site-1", false, "key-3");

    // THEN
    expect(result).toEqual({ ok: false, error, keepKey });
    expect(revalidatePath).not.toHaveBeenCalled();
  });
});

describe("updateLocationPrecision", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("sends only location_precision and returns the precision as stored", async () => {
    // GIVEN
    let sent: unknown;
    server.use(
      http.patch("*/api/v1/sites/:site_id/privacy", async ({ request }) => {
        sent = await request.json();
        return HttpResponse.json({ excluded_paths: [], excluded_ip_ranges: [], respect_dnt: false, location_precision: "region" });
      }),
    );

    // WHEN
    const result = await updateLocationPrecision("site-1", "region", "key-4");

    // THEN
    expect(result).toEqual({ ok: true, precision: "region" });
    expect(sent).toEqual({ location_precision: "region" });
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it.each([
    [problem(403, "forbidden"), "siteSettings.forbidden", false],
    [problem(503, "service_unavailable"), "locationPrecision.saveFailed", true],
  ])("explains a refusal (%#)", async (response, error, keepKey) => {
    // GIVEN
    server.use(http.patch("*/api/v1/sites/:site_id/privacy", () => response));

    // WHEN
    const result = await updateLocationPrecision("site-1", "country", "key-5");

    // THEN
    expect(result).toEqual({ ok: false, error, keepKey });
  });
});

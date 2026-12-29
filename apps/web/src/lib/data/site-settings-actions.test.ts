import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import {
  addAllowedHostname,
  addEnvironment,
  deleteEnvironment,
  removeAllowedHostname,
  rotateTrackingKey,
  updateRetention,
  updateWebsite,
} from "@/lib/data/site-settings-actions";

const revalidatePath = vi.hoisted(() => vi.fn());
vi.mock("next/cache", () => ({ revalidatePath }));

const problem = (status: number, code: string, errors?: { pointer: string; code: string; detail: string }[]) =>
  HttpResponse.json(
    { type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, request_id: "test", errors },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

type Recorded = { body: unknown; key: string | null; params: Record<string, unknown> };

async function record(request: Request, params: Record<string, unknown>): Promise<Recorded> {
  const text = await request.text();
  // Without "0", the origin matched by the handlers' leading "*".
  const named = Object.fromEntries(Object.entries(params).filter(([name]) => name !== "0"));
  return { body: text ? JSON.parse(text) : undefined, key: request.headers.get("Idempotency-Key"), params: named };
}

describe("updateWebsite", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("sends only the changed members with the Idempotency-Key and refreshes the pages", async () => {
    // GIVEN
    let sent: Recorded | undefined;
    server.use(
      http.patch("*/api/v1/sites/:site_id", async ({ request, params }) => {
        sent = await record(request, params);
        return HttpResponse.json({});
      }),
    );

    // WHEN
    const result = await updateWebsite("site-1", { timezone: "Europe/Lisbon" }, "key-1");

    // THEN
    expect(result).toEqual({ ok: true });
    expect(sent).toEqual({ body: { timezone: "Europe/Lisbon" }, key: "key-1", params: { site_id: "site-1" } });
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it("maps the API's field errors to the form's fields", async () => {
    server.use(
      http.patch("*/api/v1/sites/:site_id", () =>
        problem(422, "validation_failed", [
          { pointer: "/timezone", code: "invalid_format", detail: "x" },
          { pointer: "/reporting_currency", code: "invalid_format", detail: "x" },
          { pointer: "/personal_data_guard", code: "invalid_format", detail: "x" },
        ]),
      ),
    );

    expect(
      await updateWebsite("site-1", { timezone: "Mars/Base", reporting_currency: "USD", personal_data_guard: "block" }, "key-1"),
    ).toEqual({
      ok: false,
      fieldErrors: {
        timezone: "websitesPage.timezoneInvalid",
        reportingCurrency: "siteSettings.reportingCurrencyInvalid",
        personalDataGuard: "siteSettings.personalDataGuardInvalid",
      },
      keepKey: false,
    });
    expect(revalidatePath).not.toHaveBeenCalled();
  });

  it("explains a refusal for the user's role", async () => {
    server.use(http.patch("*/api/v1/sites/:site_id", () => problem(403, "forbidden")));

    expect(await updateWebsite("site-1", { name: "Shop" }, "key-1")).toEqual({
      ok: false,
      fieldErrors: {},
      error: "siteSettings.forbidden",
      keepKey: false,
    });
  });

  it("asks to wait while the first request with the key is still running, not naming a conflict", async () => {
    server.use(http.patch("*/api/v1/sites/:site_id", () => problem(409, "idempotency_key_in_use")));

    expect(await updateWebsite("site-1", { name: "Shop" }, "key-1")).toEqual({
      ok: false,
      fieldErrors: {},
      error: "websitesPage.stillProcessing",
      keepKey: true,
    });
  });

  it("keeps the key after a server error, which the API does not store", async () => {
    server.use(http.patch("*/api/v1/sites/:site_id", () => problem(503, "service_unavailable")));

    expect(await updateWebsite("site-1", { name: "Shop" }, "key-1")).toEqual({
      ok: false,
      fieldErrors: {},
      error: "siteSettings.saveFailed",
      keepKey: true,
    });
  });
});

describe("allowed hostnames", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("adds a hostname with the Idempotency-Key", async () => {
    // GIVEN
    let sent: Recorded | undefined;
    server.use(
      http.post("*/api/v1/sites/:site_id/hostnames", async ({ request, params }) => {
        sent = await record(request, params);
        return HttpResponse.json({ hostname: "www.shop.example.com", created_at: "2026-12-16T00:00:00Z" }, { status: 201 });
      }),
    );

    // WHEN
    const result = await addAllowedHostname("site-1", "www.shop.example.com", "key-2");

    // THEN
    expect(result).toEqual({ ok: true });
    expect(sent).toEqual({ body: { hostname: "www.shop.example.com" }, key: "key-2", params: { site_id: "site-1" } });
  });

  it("reports a hostname used by another website", async () => {
    server.use(http.post("*/api/v1/sites/:site_id/hostnames", () => problem(409, "conflict")));

    expect(await addAllowedHostname("site-1", "taken.example.com", "key-2")).toEqual({
      ok: false,
      fieldErrors: {},
      error: "siteSettings.hostnameConflict",
      keepKey: false,
    });
  });

  it("removes a hostname and explains why the last one stays", async () => {
    // GIVEN
    let sent: Recorded | undefined;
    server.use(
      http.delete("*/api/v1/sites/:site_id/hostnames/:hostname", async ({ request, params }) => {
        sent = await record(request, params);
        return new HttpResponse(null, { status: 204 });
      }),
    );

    // WHEN
    const removed = await removeAllowedHostname("site-1", "www.shop.example.com", "key-3");
    server.use(http.delete("*/api/v1/sites/:site_id/hostnames/:hostname", () => problem(409, "conflict")));
    const last = await removeAllowedHostname("site-1", "shop.example.com", "key-4");

    // THEN
    expect(removed).toEqual({ ok: true });
    expect(sent).toEqual({ body: undefined, key: "key-3", params: { site_id: "site-1", hostname: "www.shop.example.com" } });
    expect(last).toEqual({ ok: false, fieldErrors: {}, error: "siteSettings.lastHostname", keepKey: false });
  });
});

describe("rotateTrackingKey", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("sends the grace period for the previous key", async () => {
    // GIVEN
    let sent: Recorded | undefined;
    server.use(
      http.post("*/api/v1/sites/:site_id/tracking-keys/:environment/rotate", async ({ request, params }) => {
        sent = await record(request, params);
        return HttpResponse.json({});
      }),
    );

    // WHEN
    const result = await rotateTrackingKey("site-1", "production", 0, "key-5");

    // THEN
    expect(result).toEqual({ ok: true });
    expect(sent).toEqual({
      body: { previous_key_grace_hours: 0 },
      key: "key-5",
      params: { site_id: "site-1", environment: "production" },
    });
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it("reports a site that no longer exists", async () => {
    server.use(http.post("*/api/v1/sites/:site_id/tracking-keys/:environment/rotate", () => problem(404, "not_found")));

    expect(await rotateTrackingKey("site-1", "production", 24, "key-6")).toEqual({
      ok: false,
      fieldErrors: {},
      error: "siteSettings.notFound",
      keepKey: false,
    });
  });
});

describe("addEnvironment", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("sends the name with the Idempotency-Key and refreshes the pages", async () => {
    // GIVEN
    let sent: Recorded | undefined;
    server.use(
      http.post("*/api/v1/sites/:site_id/environments", async ({ request, params }) => {
        sent = await record(request, params);
        return HttpResponse.json({}, { status: 201 });
      }),
    );

    // WHEN
    const result = await addEnvironment("site-1", "staging", "key-7");

    // THEN
    expect(result).toEqual({ ok: true });
    expect(sent).toEqual({ body: { name: "staging" }, key: "key-7", params: { site_id: "site-1" } });
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it("shows an invalid name at the name field", async () => {
    server.use(
      http.post("*/api/v1/sites/:site_id/environments", () =>
        problem(422, "validation_failed", [{ pointer: "/name", code: "invalid_format", detail: "x" }]),
      ),
    );

    expect(await addEnvironment("site-1", "Staging", "key-8")).toEqual({
      ok: false,
      fieldErrors: { environment: "siteSettings.environmentInvalid" },
      keepKey: false,
    });
  });

  it("explains a name the site has, or its tenth environment", async () => {
    server.use(http.post("*/api/v1/sites/:site_id/environments", () => problem(409, "conflict")));

    expect(await addEnvironment("site-1", "staging", "key-9")).toEqual({
      ok: false,
      fieldErrors: {},
      error: "siteSettings.environmentConflict",
      keepKey: false,
    });
  });

  it("explains a role that may not add environments", async () => {
    server.use(http.post("*/api/v1/sites/:site_id/environments", () => problem(403, "forbidden")));

    expect(await addEnvironment("site-1", "staging", "key-10")).toMatchObject({ ok: false, error: "siteSettings.forbidden" });
  });
});

describe("deleteEnvironment", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("deletes the environment with the Idempotency-Key and refreshes the pages", async () => {
    // GIVEN
    let sent: Recorded | undefined;
    server.use(
      http.delete("*/api/v1/sites/:site_id/environments/:environment", async ({ request, params }) => {
        sent = await record(request, params);
        return HttpResponse.json({}, { status: 202 });
      }),
    );

    // WHEN
    const result = await deleteEnvironment("site-1", "staging", "key-11");

    // THEN
    expect(result).toEqual({ ok: true });
    expect(sent).toEqual({ body: undefined, key: "key-11", params: { site_id: "site-1", environment: "staging" } });
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it("explains a role that may not delete environments", async () => {
    server.use(http.delete("*/api/v1/sites/:site_id/environments/:environment", () => problem(403, "forbidden")));

    expect(await deleteEnvironment("site-1", "staging", "key-12")).toMatchObject({
      ok: false,
      error: "siteSettings.forbidden",
    });
  });
});

describe("updateRetention", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("sends only retention_months with the Idempotency-Key", async () => {
    // GIVEN
    let sent: Recorded | undefined;
    server.use(
      http.patch("*/api/v1/sites/:site_id", async ({ request, params }) => {
        sent = await record(request, params);
        return HttpResponse.json({});
      }),
    );

    // WHEN
    const result = await updateRetention("site-1", 3, "key-9");

    // THEN
    expect(result).toEqual({ ok: true });
    expect(sent).toEqual({ body: { retention_months: 3 }, key: "key-9", params: { site_id: "site-1" } });
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it("explains a refused change", async () => {
    // GIVEN
    server.use(http.patch("*/api/v1/sites/:site_id", () => problem(503, "service_unavailable")));

    // WHEN
    const result = await updateRetention("site-1", 1, "key-10");

    // THEN
    expect(result).toMatchObject({ ok: false, error: "retention.saveFailed" });
  });
});

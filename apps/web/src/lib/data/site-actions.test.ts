import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import { addWebsite, removeWebsite } from "@/lib/data/site-actions";

const revalidatePath = vi.hoisted(() => vi.fn());
vi.mock("next/cache", () => ({ revalidatePath }));

const problem = (status: number, code: string, errors?: { pointer: string; code: string; detail: string }[]) =>
  HttpResponse.json(
    { type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, request_id: "test", errors },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

const input = { name: "Shop", hostname: "shop.example.com", timezone: "Europe/Berlin", idempotencyKey: "key-1" };

describe("addWebsite", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("creates the site in the user's organization with the Idempotency-Key and refreshes the pages", async () => {
    // GIVEN
    let request: { body: unknown; key: string | null } | undefined;
    server.use(
      http.post("*/api/v1/organizations/:organization_id/sites", async ({ request: r }) => {
        request = { body: await r.json(), key: r.headers.get("Idempotency-Key") };
        return HttpResponse.json({ id: "new-site" }, { status: 201 });
      }),
    );

    // WHEN
    const result = await addWebsite(input);

    // THEN
    expect(result).toEqual({ ok: true, siteId: "new-site" });
    expect(request).toEqual({
      body: { name: "Shop", timezone: "Europe/Berlin", hostnames: ["shop.example.com"] },
      key: "key-1",
    });
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it("reports a hostname in use on the domain field", async () => {
    server.use(http.post("*/api/v1/organizations/:organization_id/sites", () => problem(409, "conflict")));

    expect(await addWebsite(input)).toEqual({
      ok: false,
      fieldErrors: { hostname: "websitesPage.domainExists" },
      keepKey: false,
    });
    expect(revalidatePath).not.toHaveBeenCalled();
  });

  it("maps the API's field errors to the form's fields", async () => {
    server.use(
      http.post("*/api/v1/organizations/:organization_id/sites", () =>
        problem(422, "validation_failed", [
          { pointer: "/timezone", code: "invalid_format", detail: "x" },
          { pointer: "/name", code: "invalid_format", detail: "x" },
        ]),
      ),
    );

    expect(await addWebsite(input)).toEqual({
      ok: false,
      fieldErrors: { timezone: "websitesPage.timezoneInvalid", name: "websitesPage.nameInvalid" },
      keepKey: false,
    });
  });

  it("explains a validation error without fields, a missing role and any other failure", async () => {
    server.use(http.post("*/api/v1/organizations/:organization_id/sites", () => problem(422, "validation_failed", [])));
    expect(await addWebsite(input)).toEqual({ ok: false, fieldErrors: {}, error: "websitesPage.addInvalid", keepKey: false });

    server.use(http.post("*/api/v1/organizations/:organization_id/sites", () => problem(403, "forbidden")));
    expect(await addWebsite(input)).toEqual({ ok: false, fieldErrors: {}, error: "websitesPage.addForbidden", keepKey: false });

    server.use(http.post("*/api/v1/organizations/:organization_id/sites", () => problem(500, "internal_error")));
    // A server error stores nothing with the key, so a retry may send it again.
    expect(await addWebsite(input)).toEqual({ ok: false, fieldErrors: {}, error: "websitesPage.addFailed", keepKey: true });
  });

  it("asks to wait while the first request with the key is still running, keeping the key", async () => {
    server.use(http.post("*/api/v1/organizations/:organization_id/sites", () => problem(409, "idempotency_key_in_use")));
    expect(await addWebsite(input)).toEqual({
      ok: false,
      fieldErrors: {},
      error: "websitesPage.stillProcessing",
      keepKey: true,
    });
  });
});

describe("removeWebsite", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("requests the deletion with the Idempotency-Key and refreshes the pages", async () => {
    // GIVEN
    let key: string | null = null;
    server.use(
      http.delete("*/api/v1/sites/:site_id", ({ request }) => {
        key = request.headers.get("Idempotency-Key");
        return HttpResponse.json({ id: "deletion" }, { status: 202 });
      }),
    );

    // WHEN / THEN
    expect(await removeWebsite("site-1", "key-2")).toEqual({ ok: true });
    expect(key).toBe("key-2");
    expect(revalidatePath).toHaveBeenCalledWith("/", "layout");
  });

  it("treats a site that is already gone as removed", async () => {
    server.use(http.delete("*/api/v1/sites/:site_id", () => problem(404, "not_found")));

    expect(await removeWebsite("site-1", "key-2")).toEqual({ ok: true });
  });

  it("explains that only owners may remove a website", async () => {
    server.use(http.delete("*/api/v1/sites/:site_id", () => problem(403, "forbidden")));

    expect(await removeWebsite("site-1", "key-2")).toEqual({ ok: false, error: "websitesPage.removeForbidden", keepKey: false });
    expect(revalidatePath).not.toHaveBeenCalled();
  });
});

import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { server } from "@/mocks/node";
import { deleteSchema, saveSchema, setValidationMode } from "@/lib/data/schema-actions";
import { getObservedProperties, getSchemasOverview, getSchemaVersions } from "@/lib/data/schemas";
import { emptyProperty } from "@/lib/schema-draft";

const revalidatePath = vi.hoisted(() => vi.fn());
vi.mock("next/cache", () => ({ revalidatePath }));

const SITE = "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01";

const problem = (status: number, code: string) =>
  HttpResponse.json(
    { type: `https://docs.open-metrics.com/problems/${code}`, title: code, status, code, request_id: "test" },
    { status, headers: { "Content-Type": "application/problem+json" } },
  );

describe("getSchemasOverview", () => {
  it("lists the schemas, the names sent without one but pageviews, and the environments' modes", async () => {
    // WHEN
    const overview = await getSchemasOverview(SITE);

    // THEN
    expect(overview.schemas.map((schema) => [schema.eventName, schema.version])).toEqual([
      ["checkout", 1],
      ["signup", 2],
    ]);
    expect(overview.schemas[1].properties[0]).toEqual({
      path: "plan",
      type: "string",
      required: true,
      allowedValues: ["free", "pro", "team"],
      description: null,
    });
    expect(overview.unschematized.map((event) => [event.eventName, event.propertyCount])).toEqual([
      ["purchase", 4],
      ["search", 2],
    ]);
    expect(overview.environments).toEqual([
      { name: "production", validationMode: "off" },
      { name: "staging", validationMode: "enforce" },
    ]);
  });
});

describe("getSchemaVersions and getObservedProperties", () => {
  it("read the versions newest first and the properties seen", async () => {
    expect((await getSchemaVersions(SITE, "signup"))?.map((v) => v.version)).toEqual([2, 1]);
    expect(await getObservedProperties(SITE, "search")).toEqual([
      { path: "query", types: ["string"], lastSeenAt: "2026-12-31T21:54:56Z" },
      { path: "results", types: ["integer", "null"], lastSeenAt: "2026-12-31T21:54:56Z" },
    ]);
  });

  it("answer nothing for a name without a schema or never sent, and fail on other errors", async () => {
    expect(await getSchemaVersions(SITE, "unknown")).toBeNull();
    expect(await getObservedProperties(SITE, "unknown")).toEqual([]);
    server.use(http.get("*/api/v1/sites/:site_id/observed-events/:event_name", () => problem(503, "service_unavailable")));
    await expect(getObservedProperties(SITE, "search")).rejects.toMatchObject({ status: 503 });
  });
});

describe("schema actions", () => {
  beforeEach(() => revalidatePath.mockReset());

  it("create a schema with the event name, trimmed fields and the Idempotency-Key", async () => {
    // GIVEN
    let sent: { body: unknown; key: string | null } | undefined;
    server.use(
      http.post("*/api/v1/sites/:site_id/event-schemas", async ({ request }) => {
        sent = { body: await request.json(), key: request.headers.get("Idempotency-Key") };
        return HttpResponse.json({ event_name: "purchase", version: 1, description: null, properties: [], created_at: "2026-12-26T10:00:00Z" }, { status: 201 });
      }),
    );

    // WHEN
    const result = await saveSchema(
      SITE,
      null,
      { eventName: " purchase ", description: " ", properties: [{ ...emptyProperty(), path: "plan", required: true }] },
      "key-1",
    );

    // THEN
    expect(result).toEqual({ ok: true, eventName: "purchase", version: 1 });
    expect(sent).toEqual({
      body: { event_name: "purchase", properties: [{ path: "plan", type: "string", required: true }] },
      key: "key-1",
    });
    expect(revalidatePath).toHaveBeenCalledWith("/schemas", "layout");
  });

  it("add a version with PUT, without the event name in the body", async () => {
    // GIVEN
    let sent: { body: unknown; name: unknown } | undefined;
    server.use(
      http.put("*/api/v1/sites/:site_id/event-schemas/:event_name", async ({ request, params }) => {
        sent = { body: await request.json(), name: params.event_name };
        return HttpResponse.json({ event_name: "signup", version: 3, description: "A visitor signed up.", properties: [], created_at: "2026-12-26T10:00:00Z" });
      }),
    );

    // WHEN
    const result = await saveSchema(SITE, "signup", { eventName: "signup", description: "A visitor signed up.", properties: [] }, "key-2");

    // THEN
    expect(result).toEqual({ ok: true, eventName: "signup", version: 3 });
    expect(sent).toEqual({ body: { description: "A visitor signed up.", properties: [] }, name: "signup" });
  });

  it.each([
    ["conflict", 409, "schemas.conflict"],
    ["forbidden", 403, "schemas.forbidden"],
    ["validation_failed", 422, "schemas.invalid"],
    ["idempotency_key_in_use", 409, "websitesPage.stillProcessing"],
    ["internal_error", 500, "schemas.saveFailed"],
  ])("explain a %s refusal", async (code, status, error) => {
    server.use(http.post("*/api/v1/sites/:site_id/event-schemas", () => problem(status, code)));
    const result = await saveSchema(SITE, null, { eventName: "purchase", description: "", properties: [] }, "key-3");
    expect(result).toMatchObject({ ok: false, error });
    expect(revalidatePath).not.toHaveBeenCalled();
  });

  it("delete a schema, and say when it is gone already", async () => {
    let deleted: unknown;
    server.use(
      http.delete("*/api/v1/sites/:site_id/event-schemas/:event_name", ({ params }) => {
        deleted = params.event_name;
        return new HttpResponse(null, { status: 204 });
      }),
    );
    expect(await deleteSchema(SITE, "signup", "key-4")).toMatchObject({ ok: true });
    expect(deleted).toBe("signup");
    server.use(http.delete("*/api/v1/sites/:site_id/event-schemas/:event_name", () => problem(404, "not_found")));
    expect(await deleteSchema(SITE, "signup", "key-5")).toMatchObject({ ok: false, error: "schemas.notFound" });
  });

  it("set an environment's validation mode", async () => {
    let sent: { body: unknown; environment: unknown; key: string | null } | undefined;
    server.use(
      http.patch("*/api/v1/sites/:site_id/environments/:environment", async ({ request, params }) => {
        sent = { body: await request.json(), environment: params.environment, key: request.headers.get("Idempotency-Key") };
        return HttpResponse.json({ name: "staging", validation_mode: "warn", created_at: "2026-12-25T09:00:00Z" });
      }),
    );
    expect(await setValidationMode(SITE, "staging", "warn", "key-6")).toEqual({ ok: true });
    expect(sent).toEqual({ body: { validation_mode: "warn" }, environment: "staging", key: "key-6" });
    server.use(http.patch("*/api/v1/sites/:site_id/environments/:environment", () => problem(403, "forbidden")));
    expect(await setValidationMode(SITE, "staging", "enforce", "key-8")).toMatchObject({ ok: false, error: "schemas.forbidden" });
  });
});

import { describe, expect, it, vi } from "vitest";
import { createApiClient } from "@openmetrics/api-client";
import { createApiSource } from "@/lib/data/api-source";

const json = (body: unknown) => Response.json(body);

describe("createApiSource", () => {
  it("follows cursors until the last page", async () => {
    const site = (id: string) => ({ id, name: id });
    const fetch = vi.fn(async (request: Request) => {
      const cursor = new URL(request.url).searchParams.get("cursor");
      return cursor
        ? json({ data: [site("b")], next_cursor: null })
        : json({ data: [site("a")], next_cursor: "page-2" });
    });
    const source = createApiSource(createApiClient({ baseUrl: "http://backend.test", fetch }));

    const sites = await source.listSites("org-1");

    expect(sites.map((s) => s.id)).toEqual(["a", "b"]);
    expect(fetch.mock.calls.map(([r]) => new URL(r.url).pathname + new URL(r.url).search)).toEqual([
      "/api/v1/organizations/org-1/sites?limit=100",
      "/api/v1/organizations/org-1/sites?cursor=page-2&limit=100",
    ]);
  });

  it("sends stats queries as the contract defines them", async () => {
    const fetch = vi.fn<(request: Request) => Promise<Response>>(async () => json({}));
    const source = createApiSource(createApiClient({ baseUrl: "http://backend.test", fetch }));

    await source.getAggregate("site-1", { range: "custom", from: "2026-11-02", to: "2026-12-01" });
    await source.getBreakdown("site-1", { range: "30d", dimension: "country", limit: 100 });

    const urls = fetch.mock.calls.map(([r]) => new URL(r.url));
    expect(urls[0].pathname).toBe("/api/v1/sites/site-1/stats/aggregate");
    expect(Object.fromEntries(urls[0].searchParams)).toEqual({ range: "custom", from: "2026-11-02", to: "2026-12-01" });
    expect(Object.fromEntries(urls[1].searchParams)).toEqual({ range: "30d", dimension: "country", limit: "100" });
  });

  it("sends the environment of visitors now only when one is given", async () => {
    const fetch = vi.fn<(request: Request) => Promise<Response>>(async () => json({}));
    const source = createApiSource(createApiClient({ baseUrl: "http://backend.test", fetch }));

    await source.getRealtime("site-1");
    await source.getRealtime("site-1", "staging");

    const urls = fetch.mock.calls.map(([r]) => new URL(r.url));
    expect(urls.map((url) => url.pathname + url.search)).toEqual([
      "/api/v1/sites/site-1/stats/realtime",
      "/api/v1/sites/site-1/stats/realtime?environment=staging",
    ]);
  });

  it("adds an environment with the name and the Idempotency-Key", async () => {
    const fetch = vi.fn<(request: Request) => Promise<Response>>(async () => json({}));
    const source = createApiSource(createApiClient({ baseUrl: "http://backend.test", fetch }));

    await source.createEnvironment("site-1", "staging", "key-1");

    const [request] = fetch.mock.calls[0];
    expect([request.method, new URL(request.url).pathname]).toEqual(["POST", "/api/v1/sites/site-1/environments"]);
    expect(request.headers.get("Idempotency-Key")).toBe("key-1");
    expect(await request.json()).toEqual({ name: "staging" });
  });

  it("throws ApiError for problem-details responses, through callBackend", async () => {
    const problem = {
      type: "https://docs.open-metrics.com/problems/forbidden",
      title: "Not allowed",
      status: 403,
      code: "forbidden",
      request_id: "req-1",
    };
    const fetch = vi.fn(async () => new Response(JSON.stringify(problem), { status: 403, headers: { "Content-Type": "application/problem+json" } }));
    const source = createApiSource(createApiClient({ baseUrl: "http://backend.test", fetch }));

    await expect(source.getMe()).rejects.toMatchObject({ name: "ApiError", status: 403, code: "forbidden", digest: "om-api:forbidden:req-1" });
  });
});

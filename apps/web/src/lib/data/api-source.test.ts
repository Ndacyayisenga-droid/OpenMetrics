import { describe, expect, it, vi } from "vitest";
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
    const source = createApiSource({ baseUrl: "http://backend.test", fetch });

    const sites = await source.listSites("org-1");

    expect(sites.map((s) => s.id)).toEqual(["a", "b"]);
    expect(fetch.mock.calls.map(([r]) => new URL(r.url).pathname + new URL(r.url).search)).toEqual([
      "/api/v1/organizations/org-1/sites?limit=100",
      "/api/v1/organizations/org-1/sites?cursor=page-2&limit=100",
    ]);
  });

  it("sends stats queries as the contract defines them", async () => {
    const fetch = vi.fn<(request: Request) => Promise<Response>>(async () => json({}));
    const source = createApiSource({ baseUrl: "http://backend.test", fetch });

    await source.getAggregate("site-1", { range: "custom", from: "2026-11-02", to: "2026-12-01" });
    await source.getBreakdown("site-1", { range: "30d", dimension: "country", limit: 100 });

    const urls = fetch.mock.calls.map(([r]) => new URL(r.url));
    expect(urls[0].pathname).toBe("/api/v1/sites/site-1/stats/aggregate");
    expect(Object.fromEntries(urls[0].searchParams)).toEqual({ range: "custom", from: "2026-11-02", to: "2026-12-01" });
    expect(Object.fromEntries(urls[1].searchParams)).toEqual({ range: "30d", dimension: "country", limit: "100" });
  });

  it("throws ApiError for problem-details responses", async () => {
    const problem = {
      type: "https://docs.open-metrics.com/problems/unauthenticated",
      title: "Authentication required",
      status: 401,
      code: "unauthenticated",
    };
    const fetch = vi.fn(async () => new Response(JSON.stringify(problem), { status: 401, headers: { "Content-Type": "application/problem+json" } }));
    const source = createApiSource({ baseUrl: "http://backend.test", fetch });

    await expect(source.getMe()).rejects.toMatchObject({ name: "ApiError", status: 401, code: "unauthenticated" });
  });
});

import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { server } from "@/mocks/node";
import { getSegments } from "@/lib/data/segments";

const segment = (name: string, filters: string[], deletable = true) => ({
  id: `id-${name}`,
  name,
  filters,
  deletable,
  created_at: "2026-12-14T10:15:00Z",
});

describe("getSegments", () => {
  it("returns the site's segments with the filters this version can apply", async () => {
    // GIVEN
    server.use(
      http.get("*/api/v1/sites/:site_id/segments", () =>
        HttpResponse.json({
          data: [
            segment("Germany", ["country:is:DE", "postcode:is:1"]),
            segment("Unknown", ["postcode:is:1"]),
            segment("Search", ["channel:is:organic_search"], false),
          ],
        }),
      ),
    );

    // WHEN
    const segments = await getSegments("site-segments-1");

    // THEN
    expect(segments).toEqual([
      { id: "id-Germany", name: "Germany", filters: ["country:is:DE"], deletable: true },
      { id: "id-Search", name: "Search", filters: ["channel:is:organic_search"], deletable: false },
    ]);
  });

  it("has no segments without a site, or when the backend cannot read them", async () => {
    // GIVEN
    server.use(
      http.get("*/api/v1/sites/:site_id/segments", () =>
        HttpResponse.json(
          { type: "x", title: "x", status: 503, code: "service_unavailable", request_id: "test" },
          { status: 503, headers: { "Content-Type": "application/problem+json" } },
        ),
      ),
    );

    // THEN
    expect(await getSegments(undefined)).toEqual([]);
    expect(await getSegments("site-segments-2")).toEqual([]);
  });

  it("fails the page for other errors, such as a blocked account", async () => {
    // GIVEN
    server.use(
      http.get("*/api/v1/sites/:site_id/segments", () =>
        HttpResponse.json(
          { type: "x", title: "x", status: 403, code: "account_disabled", request_id: "test" },
          { status: 403, headers: { "Content-Type": "application/problem+json" } },
        ),
      ),
    );

    // THEN
    await expect(getSegments("site-segments-3")).rejects.toThrow();
  });
});

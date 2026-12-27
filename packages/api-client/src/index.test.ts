import { describe, expect, expectTypeOf, it, vi } from "vitest";
import { ApiError, createApiClient, isProblemDetails, unwrap, type Schemas } from "./index";

const siteId = "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01";

const site: Schemas["Site"] = {
  id: siteId,
  organization_id: "0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80",
  name: "Shop",
  timezone: "Europe/Berlin",
  reporting_currency: "EUR",
  personal_data_guard: "warn",
  retention_months: 24,
  hostnames: ["shop.example.com"],
  environments: ["production"],
  created_at: "2026-12-13T09:30:00Z",
  updated_at: "2026-12-13T09:30:00Z",
};

const notFound = {
  type: "https://docs.open-metrics.com/problems/not_found",
  title: "Resource not found",
  status: 404,
  code: "not_found",
  request_id: "01JF3Q8Z5K2M7N9P4R6T8V0X44",
};

function mockFetch(status: number, body: unknown, contentType = "application/json") {
  return vi.fn(async (_request: Request) =>
    new Response(JSON.stringify(body), { status, headers: { "Content-Type": contentType } }),
  );
}

describe("createApiClient", () => {
  it("calls the contract path with the access token and returns typed data", async () => {
    const fetch = mockFetch(200, site);
    const client = createApiClient({ baseUrl: "http://backend.test", getAccessToken: () => "token-1", fetch });

    const result = await unwrap(client.GET("/api/v1/sites/{site_id}", { params: { path: { site_id: siteId } } }));

    expect(result).toEqual(site);
    expectTypeOf(result).toEqualTypeOf<Schemas["Site"]>();
    const request = fetch.mock.calls[0][0];
    expect(request.url).toBe(`http://backend.test/api/v1/sites/${siteId}`);
    expect(request.headers.get("Authorization")).toBe("Bearer token-1");
  });

  it("sends list parameters as one comma-separated value, as the contract defines", async () => {
    const fetch = mockFetch(200, {});
    const client = createApiClient({ baseUrl: "http://backend.test", fetch });

    await client.GET("/api/v1/sites/{site_id}/stats/aggregate", {
      params: { path: { site_id: siteId }, query: { range: "7d", metrics: ["visitors", "pageviews"] } },
    });

    const url = new URL(fetch.mock.calls[0][0].url);
    expect(url.searchParams.get("range")).toBe("7d");
    expect(url.searchParams.getAll("metrics")).toEqual(["visitors,pageviews"]);
  });

  it("sends no Authorization header without a token", async () => {
    const fetch = mockFetch(200, site);
    const client = createApiClient({ baseUrl: "http://backend.test", getAccessToken: () => undefined, fetch });

    await client.GET("/api/v1/sites/{site_id}", { params: { path: { site_id: siteId } } });

    expect(fetch.mock.calls[0][0].headers.has("Authorization")).toBe(false);
  });
});

describe("unwrap", () => {
  it("throws an ApiError with the problem details of an error response", async () => {
    const client = createApiClient({
      baseUrl: "http://backend.test",
      fetch: mockFetch(404, notFound, "application/problem+json"),
    });

    const error = await unwrap(client.GET("/api/v1/sites/{site_id}", { params: { path: { site_id: siteId } } })).catch(
      (e: unknown) => e,
    );

    expect(error).toBeInstanceOf(ApiError);
    expect(error).toMatchObject({ status: 404, code: "not_found", requestId: notFound.request_id });
    expect((error as ApiError).problem).toEqual(notFound);
  });

  it("reports code unknown and the X-Request-Id header when the body is not problem details", async () => {
    const fetch = vi.fn(
      async () => new Response("Bad gateway", { status: 502, headers: { "X-Request-Id": "req-9" } }),
    );
    const client = createApiClient({ baseUrl: "http://backend.test", fetch });

    const error = await unwrap(client.GET("/api/v1/me")).catch((e: unknown) => e);

    expect(error).toMatchObject({ status: 502, code: "unknown", requestId: "req-9", problem: undefined });
  });
});

describe("isProblemDetails", () => {
  it("recognises problem details and rejects other values", () => {
    expect(isProblemDetails(notFound)).toBe(true);
    expect(isProblemDetails({ message: "nope" })).toBe(false);
    expect(isProblemDetails(null)).toBe(false);
  });
});

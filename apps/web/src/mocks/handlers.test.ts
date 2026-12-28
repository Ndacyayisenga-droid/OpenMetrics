import { operationExamples } from "@openmetrics/api-client";
import { describe, expect, it } from "vitest";
import { getCurrentUser } from "@/lib/data/me";
import { createHandlers } from "@/mocks/handlers";
import { server } from "@/mocks/node";
import { seeds } from "@/mocks/seeds";

const siteId = "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01";
const organizationId = "0193b9e8-4f10-7a21-9b32-0c4d5e6f7a80";
const pathParams: Record<string, string> = {
  site_id: siteId,
  organization_id: organizationId,
  hostname: "open-metrics.com",
  environment: "production",
  deletion_request_id: "0193ba12-0a1b-7c2d-9e3f-4a5b6c7d8e90",
  // The example funnel, which the funnel stats seed knows.
  funnel_id: "0193ba30-7a8b-7c9d-8e0f-3a4b5c6d7e8f",
  // An event the schema seeds know a schema, its versions and its observed properties for.
  event_name: "signup",
};
const operations = Object.entries(operationExamples);
const call = (method: string, path: string) =>
  fetch(`http://backend.test${path.replace(/\{(\w+)\}/g, (_, name: string) => pathParams[name])}`, {
    method: method.toUpperCase(),
  });

describe("mock API handlers", () => {
  it.each(operations)("answer %s with its success status", async (_operationId, operation) => {
    const response = await call(operation.method, operation.path);

    expect(response.status).toBe(operation.status);
  });

  it.each(operations.filter(([id, op]) => !(id in seeds) && "examples" in op))(
    "answer %s with the contract's example",
    async (_operationId, operation) => {
      const response = await call(operation.method, operation.path);

      expect(await response.json()).toEqual(Object.values((operation as { examples: object }).examples)[0]);
    },
  );

  it("answer 404 not_found for a site the seeds do not know", async () => {
    const response = await fetch("http://backend.test/api/v1/sites/0193b9f0-0000-7000-8000-000000000000");

    expect(response.status).toBe(404);
    expect(await response.json()).toMatchObject({ code: "not_found" });
  });

  it("answer stats for the site's environments and 404 for others", async () => {
    const pageviews = async (query: string) => {
      const response = await fetch(`http://backend.test/api/v1/sites/${siteId}/stats/aggregate?range=30d${query}`);
      return response.ok ? ((await response.json()) as { results: { pageviews: { value: number } } }).results.pageviews.value : response.status;
    };

    const production = await pageviews("");
    const staging = await pageviews("&environment=staging");

    expect(production).toBeGreaterThan(0);
    expect(staging).toBeGreaterThan(0);
    expect(staging).toBeLessThan(production as number);
    expect(await pageviews("&environment=production")).toBe(production);
    expect(await pageviews("&environment=preview")).toBe(404);
  });

  it("name the environment in staging stats", async () => {
    const response = await fetch(`http://backend.test/api/v1/sites/${siteId}/stats/breakdown?dimension=page&environment=staging`);

    expect(((await response.json()) as { environment: string }).environment).toBe("staging");
  });

  it("can be overridden per test with other seeds", async () => {
    server.use(
      ...createHandlers({
        getMe: () => ({
          id: "u",
          email: "ada@example.com",
          display_name: "Ada Lovelace",
          locale: "en",
          account_management_url: "https://idp.example/account",
          terms: null,
          created_at: "2026-12-13T09:00:00Z",
        }),
      }),
    );

    expect((await getCurrentUser()).name).toBe("Ada");
  });
});

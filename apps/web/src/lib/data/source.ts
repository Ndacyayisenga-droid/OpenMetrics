import type { operations, Schemas } from "@openmetrics/api-client";
import { connection } from "next/server";
import { createApiSource } from "@/lib/data/api-source";

type Query<Op extends keyof operations> = NonNullable<operations[Op]["parameters"]["query"]>;

export type AggregateQuery = Query<"getStatsAggregate">;
export type TimeseriesQuery = Query<"getStatsTimeseries">;
export type BreakdownQuery = Query<"getStatsBreakdown">;
export type UsageQuery = Query<"getUsage">;

/**
 * Where the data functions get their data from. Every method returns contract types, so
 * components never depend on the API's shapes.
 */
export interface DataSource {
  getMe(): Promise<Schemas["User"]>;
  /** All organizations of the user, every page. */
  listOrganizations(): Promise<Schemas["Organization"][]>;
  /** All sites of the organization, every page. */
  listSites(organizationId: string): Promise<Schemas["Site"][]>;
  getInstallation(siteId: string): Promise<Schemas["Installation"]>;
  getAggregate(siteId: string, query: AggregateQuery): Promise<Schemas["StatsAggregate"]>;
  getTimeseries(siteId: string, query: TimeseriesQuery): Promise<Schemas["StatsTimeseries"]>;
  getBreakdown(siteId: string, query: BreakdownQuery): Promise<Schemas["StatsBreakdown"]>;
  getUsage(organizationId: string, query: UsageQuery): Promise<Schemas["Usage"]>;
}

let source: DataSource | undefined;

/**
 * The data source: the backend at `BACKEND_URL` through the client generated from the contract.
 * With API_MOCKING=enabled (pnpm dev) the MSW handlers in src/mocks answer with the contract fixtures
 * (src/mocks/fetch.ts); in tests the MSW server does (vitest.setup.ts).
 */
export async function getDataSource(): Promise<DataSource> {
  if (!source) {
    const baseUrl = process.env.BACKEND_URL ?? "http://localhost:8080";
    source = createApiSource({ baseUrl, fetch: process.env.API_MOCKING === "enabled" ? await mockedFetch() : undefined });
  }
  return source;
}

/**
 * The mock answers like the backend would: per request. `connection()` tells Next.js so, as a real
 * `fetch` does by itself; without it Next.js refuses the random request id MSW makes while prerendering.
 */
async function mockedFetch(): Promise<(request: Request) => Promise<Response>> {
  const { mockFetch } = await import("@/mocks/fetch");
  return async (request) => {
    await connection();
    return mockFetch(request);
  };
}

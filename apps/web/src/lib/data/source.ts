import type { operations, Schemas } from "@openmetrics/api-client";

type Query<Op extends keyof operations> = NonNullable<operations[Op]["parameters"]["query"]>;

export type AggregateQuery = Query<"getStatsAggregate">;
export type TimeseriesQuery = Query<"getStatsTimeseries">;
export type BreakdownQuery = Query<"getStatsBreakdown">;
export type UsageQuery = Query<"getUsage">;

/**
 * Where the data functions get their data from. Every method returns contract types, so the
 * mock and the real API are interchangeable without touching components.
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

let source: Promise<DataSource> | undefined;

/**
 * The data source for this process. `DATA_SOURCE=api` uses the backend at `BACKEND_URL` through
 * the generated client; anything else uses the in-memory mock.
 *
 * TODO(P0-18, #18): replace the in-memory mock with MSW handlers generated from the contract,
 * so the API source is used everywhere.
 */
export function getDataSource(): Promise<DataSource> {
  source ??=
    process.env.DATA_SOURCE === "api"
      ? import("@/lib/data/api-source").then((m) =>
          m.createApiSource({ baseUrl: process.env.BACKEND_URL ?? "http://localhost:8080" }),
        )
      : import("@/lib/data/mock-source").then((m) => m.mockSource);
  return source;
}

import { operationExamples, type Schemas } from "@openmetrics/api-client";
import type { SeedRequest } from "@/mocks/handlers";

/**
 * Mock data of the Event Schemas pages: the contract's example schemas (checkout and signup) and environments, and an
 * observed-properties catalogue in which purchase and search have no schema yet, so a schema can be created from them.
 * Matches the Explorer's mock events (src/mocks/explorer.ts).
 */

const seen = (first: string, last: string) => ({ first_seen_at: first, last_seen_at: last });

const observed: Schemas["ObservedEvent"][] = [
  { event_name: "pageview", ...seen("2026-12-10T09:12:40Z", "2026-12-31T21:58:02Z"), properties: [] },
  {
    event_name: "purchase",
    ...seen("2026-12-14T11:00:00Z", "2026-12-31T21:55:43Z"),
    properties: [
      { path: "coupon", types: ["string", "integer"], ...seen("2026-12-20T10:00:00Z", "2026-12-30T10:00:00Z") },
      { path: "plan", types: ["string"], ...seen("2026-12-14T11:00:00Z", "2026-12-31T21:55:43Z") },
      { path: "seats", types: ["integer", "decimal"], ...seen("2026-12-14T11:00:00Z", "2026-12-31T21:55:43Z") },
      { path: "trial", types: ["boolean"], ...seen("2026-12-14T11:00:00Z", "2026-12-31T21:55:43Z") },
    ],
  },
  {
    event_name: "search",
    ...seen("2026-12-12T08:30:00Z", "2026-12-31T21:54:56Z"),
    properties: [
      { path: "query", types: ["string"], ...seen("2026-12-12T08:30:00Z", "2026-12-31T21:54:56Z") },
      { path: "results", types: ["integer", "null"], ...seen("2026-12-12T08:30:00Z", "2026-12-31T21:54:56Z") },
    ],
  },
  {
    event_name: "signup",
    ...seen("2026-12-11T15:20:00Z", "2026-12-31T21:57:15Z"),
    properties: [
      { path: "plan", types: ["string"], ...seen("2026-12-11T15:20:00Z", "2026-12-31T21:57:15Z") },
      { path: "source.campaign", types: ["string"], ...seen("2026-12-18T09:00:00Z", "2026-12-31T21:57:15Z") },
    ],
  },
];

const latest = () => (Object.values(operationExamples.listEventSchemas.examples)[0] as Schemas["EventSchemaPage"]).data;
const signupVersions = () => (Object.values(operationExamples.listEventSchemaVersions.examples)[0] as Schemas["EventSchemaPage"]).data;

/** The seed resolvers of the schema operations, for the seeded site only. */
export function schemaSeeds(siteId: string) {
  const forSite =
    <T,>(resolve: (request: SeedRequest) => T | undefined) =>
    (request: SeedRequest): T | undefined =>
      request.params.site_id === siteId ? resolve(request) : undefined;
  return {
    listObservedEvents: forSite(() => ({
      data: observed.map(({ event_name, first_seen_at, last_seen_at, properties }) => ({
        event_name,
        first_seen_at,
        last_seen_at,
        property_count: properties.length,
      })),
    })),
    getObservedEvent: forSite(({ params }) => observed.find((event) => event.event_name === params.event_name)),
    listEventSchemas: forSite(() => ({ data: latest(), next_cursor: null })),
    getEventSchema: forSite(({ params }) => latest().find((schema) => schema.event_name === params.event_name)),
    listEventSchemaVersions: forSite(({ params }) => {
      if (params.event_name === "signup") return { data: signupVersions(), next_cursor: null };
      const schema = latest().find((s) => s.event_name === params.event_name);
      return schema ? { data: [schema], next_cursor: null } : undefined;
    }),
    listEnvironments: forSite(() => Object.values(operationExamples.listEnvironments.examples)[0] as Schemas["EnvironmentList"]),
  };
}

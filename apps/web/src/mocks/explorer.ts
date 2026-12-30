import { operationExamples, type Schemas } from "@openmetrics/api-client";
import { toExplorerEvent } from "@/lib/data/explorer-mappers";
import { matchesFilters, toExplorerFilters } from "@/lib/explorer-filters";
import type { SeedRequest } from "@/mocks/handlers";

/**
 * Mock data of the Event Explorer: events of the seeded site in the shape of the contract's `ExplorerEvent`, for the
 * list endpoint (seeds.ts) and the generated live stream (explorer-stream.ts). Fixed in December 2026 like the other
 * seeds.
 */

interface Template {
  name: string;
  path: string;
  referrer?: string;
  channel: string;
  country: string;
  city: string;
  browser: string;
  os: string;
  device: string;
  properties: Record<string, unknown>;
  revenue?: { amount: string; currency: string };
  schemaVersion?: number;
  status?: Schemas["ExplorerEvent"]["validation_status"];
}

const templates: Template[] = [
  { name: "pageview", path: "/pricing", referrer: "google.com", channel: "organic_search", country: "DE", city: "Berlin", browser: "Firefox", os: "Linux", device: "desktop", properties: {} },
  { name: "signup", path: "/signup", channel: "direct", country: "UG", city: "Kampala", browser: "Chrome", os: "Android", device: "mobile", properties: { plan: "starter", "source.campaign": "december-launch" }, schemaVersion: 2, status: "valid" },
  { name: "pageview", path: "/docs", referrer: "github.com", channel: "referral", country: "US", city: "Seattle", browser: "Safari", os: "macOS", device: "desktop", properties: {} },
  { name: "purchase", path: "/checkout", channel: "direct", country: "FR", city: "Lyon", browser: "Edge", os: "Windows", device: "desktop", properties: { plan: "team", seats: 5, trial: false }, revenue: { amount: "49.00", currency: "EUR" }, schemaVersion: 1, status: "warned" },
  { name: "search", path: "/docs", channel: "direct", country: "KE", city: "Nairobi", browser: "Chrome", os: "Windows", device: "desktop", properties: { query: "server-side tracking", results: 12 } },
  { name: "pageview", path: "/", referrer: "news.ycombinator.com", channel: "referral", country: "GB", city: "London", browser: "Chrome", os: "iOS", device: "mobile", properties: {} },
];

/** An event from template `index`, received at `receivedAt`, with the given ID. */
export function explorerEvent(index: number, receivedAt: Date, id: string, environment = "production"): Schemas["ExplorerEvent"] {
  const template = templates[index % templates.length];
  return {
    event_id: id,
    name: template.name,
    environment,
    timestamp: new Date(receivedAt.getTime() - 300).toISOString(),
    received_at: receivedAt.toISOString(),
    page: { hostname: "open-metrics.com", path: template.path },
    referrer: { hostname: template.referrer ?? "", path: template.referrer ? "/" : "" },
    channel: template.channel,
    utm: { source: "", medium: "", campaign: "", term: "", content: "" },
    country: template.country,
    region: "",
    city: template.city,
    browser: template.browser,
    browser_version: "133",
    os: template.os,
    os_version: "",
    device_type: template.device,
    is_bot: false,
    properties: template.properties,
    revenue: template.revenue ?? null,
    schema_version: template.schemaVersion ?? null,
    validation_status: template.status ?? "unvalidated",
  };
}

/** When the newest stored event was received. */
export const NEWEST_STORED = Date.parse("2026-12-31T21:58:02Z");

/** The seeded site's stored events, newest first: one every 47 seconds before the end of the seeded month. */
const stored: Schemas["ExplorerEvent"][] = Array.from({ length: 60 }, (_, i) =>
  explorerEvent(i, new Date(NEWEST_STORED - i * 47_000), `0193f0a1-0000-7000-8000-${String(i + 1).padStart(12, "0")}`),
);

/**
 * `listEvents` for the seeded site: the stored events of the environment, name and filters, a page at a time. The
 * window is left out: the seeded events all lie within the last hour of the seeded month.
 */
export function listExplorerEvents(siteId: string, environments: string[]) {
  return ({ params, query }: SeedRequest): Schemas["ExplorerEventPage"] | undefined => {
    const environment = query.get("environment") ?? "production";
    if (params.site_id !== siteId || !environments.includes(environment)) return undefined;
    const name = query.get("event_name");
    const filters = toExplorerFilters({ path: query.get("path"), country: query.get("country"), property: query.get("property") });
    const limit = Number(query.get("limit") ?? 50);
    const start = Number(query.get("cursor") ?? 0);
    const matching =
      environment === "production"
        ? stored.filter((event) => (!name || event.name === name) && matchesFilters(toExplorerEvent(event), filters))
        : [];
    const page = matching.slice(start, start + limit);
    return { data: page, next_cursor: start + limit < matching.length ? String(start + limit) : null };
  };
}

/** `listDiagnostics` for the seeded site: the contract's example rejected and warned events, of the outcome asked. */
export function listDiagnostics(siteId: string, environments: string[]) {
  const example = Object.values(operationExamples.listDiagnostics.examples)[0] as Schemas["DiagnosticPage"];
  return ({ params, query }: SeedRequest): Schemas["DiagnosticPage"] | undefined => {
    const environment = query.get("environment") ?? "production";
    if (params.site_id !== siteId || !environments.includes(environment)) return undefined;
    const outcome = query.get("outcome");
    const data = environment === "production" ? example.data.filter((entry) => !outcome || entry.outcome === outcome) : [];
    return { data, next_cursor: null };
  };
}

import type { Schemas } from "@openmetrics/api-client";
import {
  toBreakdownShares,
  toCountryShares,
  toDeviceShares,
  toPlaceShares,
  toStatMetrics,
  toTrafficPoints,
  toValueShares,
} from "@/lib/data/mappers";
import type { BreakdownShare, CountryShare, DeviceShare, StatMetric, TrafficPoint, ValueShare } from "@/lib/data/types";
import { t, type MessageKey } from "@/lib/messages";

// Shared dashboard links (feature A19): what the public /share/{token} page shows, in the dashboard components' terms.
// A plain module, so the server page and the tests can use it.

/** The ranges a shared link offers (contracts/openapi.yaml, `SharedRange`), in the order of the menu. */
export const SHARED_RANGES = ["today", "yesterday", "7d", "30d", "90d", "month", "last_month"] as const;

export type SharedRange = (typeof SHARED_RANGES)[number];

/** The range of a `?range=` value; the last 30 days for anything else. */
export function sharedRange(value: string | string[] | undefined): SharedRange {
  return SHARED_RANGES.find((range) => range === value) ?? "30d";
}

/** The views a link can share, in the contract's order, with their labels. */
export const SHARED_SECTIONS: readonly { value: Schemas["SharedSection"]; label: MessageKey; hint: MessageKey }[] = [
  { value: "traffic", label: "sharing.section.traffic", hint: "sharing.sectionHint.traffic" },
  { value: "sources", label: "sharing.section.sources", hint: "sharing.sectionHint.sources" },
  { value: "pages", label: "sharing.section.pages", hint: "sharing.sectionHint.pages" },
  { value: "locations", label: "sharing.section.locations", hint: "sharing.sectionHint.locations" },
  { value: "devices", label: "sharing.section.devices", hint: "sharing.sectionHint.devices" },
  { value: "goals", label: "sharing.section.goals", hint: "sharing.sectionHint.goals" },
];

/** A goal's conversions, as the shared page lists them. */
export interface SharedGoal {
  name: string;
  conversions: number;
  total: number;
  /** In percent with one decimal; null without visits. */
  rate: number | null;
}

/** What the shared page shows; a view is undefined when the link does not share it. */
export interface SharedView {
  siteName: string;
  range: Schemas["ResolvedRange"];
  stats?: StatMetric[];
  traffic?: TrafficPoint[];
  channels?: BreakdownShare[];
  sources?: BreakdownShare[];
  pages?: BreakdownShare[];
  countries?: CountryShare[];
  places?: BreakdownShare[];
  devices?: DeviceShare[];
  browsers?: ValueShare[];
  os?: ValueShare[];
  goals?: SharedGoal[];
}

/** The cards of the totals that a shared link returns: visitors, visits, pageviews and bounce rate. */
const SHARED_CARDS: readonly StatMetric["id"][] = ["visitors", "visits", "pageviews", "bounceRate"];

/** The numbers of a shared link in the terms of the dashboard's components. */
export function toSharedView(dashboard: Schemas["SharedDashboard"]): SharedView {
  const view: SharedView = { siteName: dashboard.site_name, range: dashboard.range };
  if (dashboard.aggregate && dashboard.timeseries) {
    view.stats = toStatMetrics(dashboard.aggregate, dashboard.timeseries, t("compare.with.previous_period")).filter(
      (metric) => SHARED_CARDS.includes(metric.id),
    );
    view.traffic = toTrafficPoints(dashboard.timeseries);
  }
  for (const breakdown of dashboard.breakdowns) {
    switch (breakdown.dimension) {
      case "channel":
        view.channels = toBreakdownShares(breakdown);
        break;
      case "source":
        view.sources = toBreakdownShares(breakdown);
        break;
      case "page":
        view.pages = toBreakdownShares(breakdown);
        break;
      case "country":
        view.countries = toCountryShares(breakdown);
        view.places = toPlaceShares(breakdown);
        break;
      case "device":
        view.devices = toDeviceShares(breakdown);
        break;
      case "browser":
        view.browsers = toValueShares(breakdown);
        break;
      case "os":
        view.os = toValueShares(breakdown);
        break;
    }
  }
  if (dashboard.conversions) {
    view.goals = dashboard.conversions.goals.map((goal) => ({
      name: goal.name,
      conversions: goal.conversions,
      total: goal.total,
      rate: goal.conversion_rate === null ? null : Math.round(goal.conversion_rate * 1000) / 10,
    }));
  }
  return view;
}

/** The cookie that keeps a link's password grant, scoped to the link's page. */
export const GRANT_COOKIE = "om_share_grant";

/** The path of a link's page, which the grant cookie is scoped to. */
export const sharePath = (token: string) => `/share/${token}`;

/** The form of the tokens of shared links (contracts/openapi.yaml, `SharedDashboardToken`). */
export const SHARE_TOKEN = /^[A-Za-z0-9_-]{20,64}$/;

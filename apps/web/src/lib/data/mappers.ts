import type { Schemas } from "@openmetrics/api-client";
import countryCodes from "i18n-iso-countries";
import type {
  CountryShare,
  CurrentUser,
  DeviceShare,
  PageShare,
  SiteOption,
  StatMetric,
  TrafficPoint,
  UsageSummary,
  Website,
} from "@/lib/data/types";

/** Pure functions from contract types to component props. */

const round1 = (value: number) => Math.round(value * 10) / 10;

/** Percentage change from `previous` to `current`, rounded to one decimal; 0 without a previous value. */
export function percentChange(current: number, previous: number | undefined): number {
  if (!previous) return 0;
  return round1(((current - previous) / previous) * 100);
}

export function toCurrentUser(user: Pick<Schemas["User"], "display_name" | "email">): CurrentUser {
  const fullName = user.display_name?.trim() || user.email.split("@")[0];
  return {
    name: fullName.split(/\s+/)[0],
    fullName,
    email: user.email,
    initial: fullName.charAt(0).toUpperCase(),
  };
}

const statCards = [
  { id: "visitors", metric: "visitors", series: "visitors", tone: "violet" },
  { id: "avgDailyVisitors", metric: "average_daily_visitors", series: "visitors", tone: "blue" },
  { id: "pageviews", metric: "pageviews", series: "pageviews", tone: "green" },
  { id: "customEvents", metric: "custom_events", series: "custom_events", tone: "orange" },
] as const;

/**
 * The four dashboard cards. `previous` is the aggregate of the period of the same length just
 * before the range; the sparkline is the metric per day (daily unique visitors for both visitor
 * cards).
 */
export function toStatMetrics(
  current: Schemas["StatsAggregate"],
  previous: Schemas["StatsAggregate"] | null,
  series: Schemas["StatsTimeseries"],
): StatMetric[] {
  return statCards.map(({ id, metric, series: seriesMetric, tone }) => {
    const value = current.results[metric]?.value ?? 0;
    return {
      id,
      labelKey: `stats.${id}`,
      definitionKey: `stats.${id}.definition`,
      value,
      change: percentChange(value, previous?.results[metric]?.value),
      tone,
      trend: series.points.map((p) => p[seriesMetric] ?? 0),
    };
  });
}

export function toTrafficPoints(series: Schemas["StatsTimeseries"]): TrafficPoint[] {
  // `start` is a local time with the site's offset, so its date and time parts are the local date and hour.
  return series.points.map((p) => ({
    date: p.start.slice(0, 10),
    ...(series.interval === "hour" && { time: p.start.slice(11, 16) }),
    visitors: p.visitors ?? 0,
    pageviews: p.pageviews ?? 0,
  }));
}

/** Each row's share of the metric summed over all returned rows, in percent. */
function shares<T extends Schemas["BreakdownRow"]>(rows: readonly T[], metric: "visitors" | "pageviews") {
  const total = rows.reduce((sum, row) => sum + row[metric], 0);
  return rows.map((row) => ({ row, share: total ? (row[metric] / total) * 100 : 0 }));
}

const regionNames = new Intl.DisplayNames(["en"], { type: "region" });

/** The top `top` countries by visitors on the world map, plus "Others" for the remaining rows and unknown locations. */
export function toCountryShares(breakdown: Schemas["StatsBreakdown"], top = 4): CountryShare[] {
  const all = shares(breakdown.rows, "visitors");
  const known = all.filter(({ row }) => row.value !== null).slice(0, top);
  const items: CountryShare[] = known.map(({ row, share }) => {
    const code = row.value as string;
    return {
      isoNumeric: countryCodes.alpha2ToNumeric(code) ?? null,
      name: regionNames.of(code) ?? code,
      share: round1(share),
    };
  });
  const others = all.filter((entry) => !known.includes(entry)).reduce((sum, { share }) => sum + share, 0);
  if (others > 0) items.push({ isoNumeric: null, name: "Others", share: round1(others) });
  return items;
}

export function toPageShares(breakdown: Schemas["StatsBreakdown"], top = 5): PageShare[] {
  return shares(breakdown.rows, "pageviews")
    .filter(({ row }) => row.value !== null)
    .slice(0, top)
    .map(({ row, share }) => ({ path: row.value as string, share: round1(share) }));
}

const deviceKeys = ["desktop", "mobile", "tablet"] as const;

/** Shares of visitors by device type. Unknown devices are left out. */
export function toDeviceShares(breakdown: Schemas["StatsBreakdown"]): DeviceShare[] {
  const rows = breakdown.rows.filter((row): row is typeof row & { value: DeviceShare["key"] } =>
    deviceKeys.includes(row.value as DeviceShare["key"]),
  );
  return shares(rows, "visitors").map(({ row, share }) => ({
    key: row.value,
    labelKey: `devices.${row.value}`,
    share: round1(share),
  }));
}

export function toSiteOption(site: Pick<Schemas["Site"], "id" | "name" | "hostnames">): SiteOption {
  return { id: site.id, label: site.hostnames[0] ?? site.name };
}

export function toWebsite(site: Schemas["Site"], installation: Schemas["Installation"] | undefined): Website {
  return {
    ...toSiteOption(site),
    name: site.name,
    addedOn: site.created_at.slice(0, 10),
    installation: installation?.status ?? "unknown",
  };
}

/** Billable events per month, and the current month (the month of `usage.to`) so far. */
export function toUsageSummary(usage: Schemas["Usage"]): UsageSummary {
  const months = new Map<string, number>();
  for (const day of usage.days) {
    const month = `${day.date.slice(0, 7)}-01`;
    months.set(month, (months.get(month) ?? 0) + day.billable_events);
  }
  const history = [...months].sort(([a], [b]) => a.localeCompare(b)).map(([month, events]) => ({ month, events }));
  return {
    eventsUsed: months.get(`${usage.to.slice(0, 7)}-01`) ?? 0,
    history,
  };
}

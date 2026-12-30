import type { Schemas } from "@openmetrics/api-client";
import countryCodes from "i18n-iso-countries";
import { formatShortDate, t } from "@/lib/messages";
import { placeName } from "@/lib/places";
import type {
  AccountProfile,
  BreakdownShare,
  CountryShare,
  CurrentUser,
  DeviceShare,
  EventCount,
  EventPoint,
  Legal,
  PageShare,
  PageStats,
  SiteOption,
  StatMetric,
  TrafficPoint,
  UsagePeriodSummary,
  UsageSummary,
  ValueShare,
  Website,
} from "@/lib/data/types";

/** Pure functions from contract types to component props. */

const round1 = (value: number) => Math.round(value * 10) / 10;

/** Percentage change from `previous` to `current`, rounded to one decimal; null without a previous value or from 0. */
export function percentChange(current: number, previous: number | undefined): number | null {
  if (previous === undefined) return null;
  // A rise from nothing has no percentage.
  if (previous === 0) return current === 0 ? 0 : null;
  return round1(((current - previous) / previous) * 100);
}

/**
 * Change of a rate from `previous` to `current`, both in percent, in percentage points rounded to one decimal: 40 % to
 * 42 % is +2.0, not +5.0 %. Null without a previous value.
 */
export function pointsChange(current: number, previous: number | undefined): number | null {
  if (previous === undefined) return null;
  return round1(current - previous);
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

export function toAccountProfile(user: Schemas["User"]): AccountProfile {
  return { ...toCurrentUser(user), accountManagementUrl: user.account_management_url };
}

/** The user's terms status, and the legal pages of the website at `websiteUrl`. */
export function toLegal(user: Schemas["User"], websiteUrl: string): Legal {
  return {
    terms: user.terms ? { version: user.terms.version, acceptedAt: user.terms.accepted_at } : null,
    links: {
      terms: `${websiteUrl}/terms`,
      privacy: `${websiteUrl}/privacy`,
      dpa: `${websiteUrl}/dpa`,
      subprocessors: `${websiteUrl}/subprocessors`,
    },
  };
}

const statCards = [
  { id: "visitors", metric: "visitors", series: "visitors", tone: "violet", glossary: "visitors" },
  { id: "visits", metric: "visits", series: "visits", tone: "cyan", glossary: "visits" },
  { id: "pageviews", metric: "pageviews", series: "pageviews", tone: "green", glossary: "pageviews" },
  { id: "bounceRate", metric: "bounce_rate", series: "bounce_rate", tone: "pink", glossary: "bounce-rate" },
  // The timeseries has no visit duration or views per visit, so these two cards have no sparkline.
  { id: "visitDuration", metric: "visit_duration", series: null, tone: "violet", glossary: "visit-duration" },
  { id: "viewsPerVisit", metric: "views_per_visit", series: null, tone: "cyan", glossary: "views-per-visit" },
  { id: "avgDailyVisitors", metric: "average_daily_visitors", series: "visitors", tone: "blue", glossary: "average-daily-visitors" },
  { id: "customEvents", metric: "custom_events", series: "custom_events", tone: "orange", glossary: "custom-events" },
] as const;

/** Bounce rate is a share from 0 to 1; the card shows it as a percentage with one decimal. */
const asPercent = (share: number | null | undefined) => (share == null ? null : round1(share * 100));

/**
 * The eight dashboard cards, each with its change against the aggregate's comparison, if it has one, and the
 * sparkline: the metric per day (daily unique visitors for both visitor cards; for bounce rate 0 on a day without
 * visits; none for visit duration and views per visit). Visit duration is in seconds and views per visit has two
 * decimals; both are null without visits that have them. `comparedWith` says what the comparison is, for the
 * change's label.
 */
export function toStatMetrics(
  current: Schemas["StatsAggregate"],
  series: Schemas["StatsTimeseries"],
  comparedWith: string | null = null,
): StatMetric[] {
  const comparison = current.comparison?.results;
  return statCards.map(({ id, metric, series: seriesMetric, tone, glossary }) => {
    const percent = metric === "bounce_rate";
    // Averages over visits: none without visits, rather than 0.
    const average = metric === "visit_duration" || metric === "views_per_visit";
    const read = (results: Schemas["AggregateResults"] | undefined) => {
      const value = results?.[metric]?.value;
      if (percent) return asPercent(value);
      if (average) return value == null ? null : Math.round(value * 100) / 100;
      return value ?? 0;
    };
    const value = read(current.results);
    return {
      id,
      labelKey: `stats.${id}`,
      glossary,
      value,
      format: percent ? "percent" : metric === "visit_duration" ? "duration" : "number",
      lowerIsBetter: percent,
      change: !comparison
        ? null
        : value == null
          ? average
            ? null
            : 0
          : (percent ? pointsChange : percentChange)(value, read(comparison) ?? undefined),
      changeUnit: percent ? "points" : "percent",
      comparedWith: comparison ? comparedWith : null,
      tone,
      trend:
        seriesMetric === null
          ? []
          : series.points.map((p) => (percent ? (asPercent(p.bounce_rate) ?? 0) : (p[seriesMetric] ?? 0))),
    };
  });
}

/**
 * The dashboard's Conversions card, which takes the Custom events card's place once the site has goals: the
 * conversions of all its goals together, with the change of that sum against the comparison range but without a
 * sparkline (the conversions API has no timeseries). Null without goals, so the Custom events card stays.
 */
export function toConversionsMetric(
  conversions: Schemas["StatsConversions"] | null,
  compared: string | null = null,
): StatMetric | null {
  if (!conversions || conversions.goals.length === 0) return null;
  const sum = (goals: readonly { conversions: number }[]) => goals.reduce((total, goal) => total + goal.conversions, 0);
  return {
    id: "conversions",
    labelKey: "stats.conversions",
    glossary: "conversions",
    value: sum(conversions.goals),
    format: "number",
    lowerIsBetter: false,
    change: conversions.comparison ? percentChange(sum(conversions.goals), sum(conversions.comparison.goals)) : null,
    changeUnit: "percent",
    comparedWith: conversions.comparison ? compared : null,
    tone: "orange",
    trend: [],
  };
}

/**
 * What a comparison is, for labels: "the previous period", "the same dates a year earlier", or the dates of a custom
 * comparison as the API resolved them; null without a comparison.
 */
export function comparedWith(
  compare: string | undefined,
  resolved: { from: string; to: string } | undefined,
): string | null {
  if (!compare || !resolved) return null;
  if (compare === "previous_period") return t("compare.with.previous_period");
  if (compare === "previous_year") return t("compare.with.previous_year");
  return t("compare.with.custom", { from: formatShortDate(resolved.from), to: formatShortDate(resolved.to) });
}

/** The local date, and for hourly points the local hour, of a timeseries point. */
function pointTime(series: Pick<Schemas["StatsTimeseries"], "interval">, start: string) {
  // `start` is a local time with the site's offset, so its date and time parts are the local date and hour.
  return { date: start.slice(0, 10), ...(series.interval === "hour" && { time: start.slice(11, 16) }) };
}

/** Visitors and pageviews of each point, with the comparison's point at the same position, if any. */
export function toTrafficPoints(series: Schemas["StatsTimeseries"]): TrafficPoint[] {
  const previous = series.comparison?.points ?? [];
  return series.points.map((p, i) => {
    const before = previous[i];
    return {
      ...pointTime(series, p.start),
      visitors: p.visitors ?? 0,
      pageviews: p.pageviews ?? 0,
      ...(before && {
        previous: { ...pointTime(series, before.start), visitors: before.visitors ?? 0, pageviews: before.pageviews ?? 0 },
      }),
    };
  });
}

/** Custom events of each point, with the comparison's at the same position, if any. */
export function toEventPoints(series: Schemas["StatsTimeseries"]): EventPoint[] {
  const previous = series.comparison?.points ?? [];
  return series.points.map((p, i) => {
    const { date, time } = pointTime(series, p.start);
    const before = previous[i];
    return {
      date: time ? `${date}T${time}` : date,
      customEvents: p.custom_events ?? 0,
      ...(before && { previousCustomEvents: before.custom_events ?? 0 }),
    };
  });
}

/** Event names with their share of the custom events of all returned names. */
export function toEventCounts(events: Schemas["StatsEvents"]): EventCount[] {
  const total = events.rows.reduce((sum, row) => sum + row.custom_events, 0);
  return events.rows.map((row) => ({
    name: row.name,
    customEvents: row.custom_events,
    visitors: row.visitors,
    share: total ? round1((row.custom_events / total) * 100) : 0,
  }));
}

/** Each row's share of the metric summed over all returned rows, in percent. */
function shares<T extends Schemas["BreakdownRow"]>(rows: readonly T[], metric: "visitors" | "pageviews" | "visits") {
  const total = rows.reduce((sum, row) => sum + (row[metric] ?? 0), 0);
  return rows.map((row) => ({ row, share: total ? ((row[metric] ?? 0) / total) * 100 : 0 }));
}

const regionNames = new Intl.DisplayNames(["en"], { type: "region" });

/** The top `top` countries by visitors on the world map, plus "Others" for the remaining rows and unknown locations. */
export function toCountryShares(breakdown: Schemas["StatsBreakdown"], top = 4): CountryShare[] {
  const all = shares(breakdown.rows, "visitors");
  const known = all.filter(({ row }) => row.value !== null).slice(0, top);
  const items: CountryShare[] = known.map(({ row, share }) => {
    const code = row.value as string;
    return {
      code,
      isoNumeric: countryCodes.alpha2ToNumeric(code) ?? null,
      name: regionNames.of(code) ?? code,
      share: round1(share),
    };
  });
  const others = all.filter((entry) => !known.includes(entry)).reduce((sum, { share }) => sum + share, 0);
  if (others > 0) items.push({ code: null, isoNumeric: null, name: "Others", share: round1(others) });
  return items;
}

export { placeName };

/** The top `top` locations by visitors, as {@link toBreakdownShares}, with their countries spelled out. */
export function toPlaceShares(breakdown: Schemas["StatsBreakdown"], top = 10): BreakdownShare[] {
  return toBreakdownShares(breakdown, top).map((row) => (row.value === null ? row : { ...row, label: placeName(row.value) }));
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

/** The top `top` values by visitors (unknown included, as null), with their share of the returned rows. */
export function toValueShares(breakdown: Schemas["StatsBreakdown"], top = 5): ValueShare[] {
  return shares(breakdown.rows, "visitors")
    .slice(0, top)
    .map(({ row, share }) => ({ value: row.value, share: round1(share) }));
}

/** The top `top` values by visitors (none included, as null), with their counts and share of the returned rows. */
export function toBreakdownShares(breakdown: Schemas["StatsBreakdown"], top = 10): BreakdownShare[] {
  // A breakdown of visits has visits in every row; their shares add up to 100 %, as visits are counted once.
  const visits = breakdown.rows.some((row) => row.visits !== undefined);
  return shares(breakdown.rows, visits ? "visits" : "visitors")
    .slice(0, top)
    .map(({ row, share }) => ({
      value: row.value,
      visitors: row.visitors,
      pageviews: row.pageviews,
      ...(visits && { visits: row.visits ?? 0 }),
      share: round1(share),
    }));
}

/** The pages of the visits, with bounce rates in percent. */
export function toPageStats(pages: Schemas["StatsPages"]): PageStats[] {
  return pages.rows.map((row) => ({
    page: row.page,
    entries: row.entries,
    bounceRate: asPercent(row.bounce_rate),
    exits: row.exits,
    pageviews: row.pageviews,
    timeOnPage: row.time_on_page,
    scrollDepth: row.scroll_depth,
  }));
}

export function toSiteOption(site: Pick<Schemas["Site"], "id" | "name" | "hostnames" | "environments">): SiteOption {
  return { id: site.id, label: site.hostnames[0] ?? site.name, environments: site.environments };
}

export function toWebsite(
  site: Schemas["Site"],
  installation: Schemas["Installation"] | undefined,
  usage: Schemas["Usage"] | undefined,
): Website {
  return {
    ...toSiteOption(site),
    name: site.name,
    addedOn: site.created_at.slice(0, 10),
    installation: installation?.status ?? "unknown",
    // The ledger lists only sites with usage in the range.
    eventsThisMonth: usage ? (usage.sites.find(({ site_id }) => site_id === site.id)?.billable_events ?? 0) : null,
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
    countedThrough: usage.ledger_complete_through,
    history,
    period: toUsagePeriod(usage.current_period),
  };
}

export function toUsagePeriod(period: Schemas["UsagePeriod"]): UsagePeriodSummary {
  return {
    startsOn: period.starts_on,
    endsOn: period.ends_on,
    planName: period.plan.name,
    productionEvents: period.production_events,
    nonProductionEvents: period.non_production_events,
    productionAllowance: period.production_allowance,
    nonProductionAllowance: period.non_production_allowance,
    productionForecast: period.production_forecast,
  };
}

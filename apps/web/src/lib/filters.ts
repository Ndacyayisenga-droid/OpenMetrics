import type { Schemas } from "@openmetrics/api-client";
import { placeName } from "@/lib/places";
import { t, type MessageKey } from "@/lib/messages";

// Filters of the stats API (contracts/openapi.yaml, the Stats tag): `dimension:operator:value` triples in the
// repeated `?filter=` parameter, all of which an event must match.

/** The dimensions a filter can compare, in the order of the add-filter form. */
export const FILTER_DIMENSIONS = [
  "page",
  "referrer",
  "source",
  "channel",
  "medium",
  "campaign",
  "term",
  "content",
  "country",
  "region",
  "city",
  "device",
  "browser",
  "os",
] as const satisfies readonly Schemas["Dimension"][];

export type FilterDimension = (typeof FILTER_DIMENSIONS)[number];

/** The operators of the stats API, in the order of the add-filter form. */
export const FILTER_OPERATORS = ["is", "is_not", "contains", "does_not_contain"] as const;

export type FilterOperator = (typeof FILTER_OPERATORS)[number];

/** The most filters the stats API accepts at once. */
export const MAX_FILTERS = 5;

/** The longest value the stats API accepts. */
export const MAX_FILTER_VALUE_LENGTH = 500;

export interface Filter {
  dimension: FilterDimension;
  operator: FilterOperator;
  value: string;
}

/** A `?filter=` parameter, or null if it is not a triple the stats API accepts. */
export function parseFilter(text: string): Filter | null {
  const first = text.indexOf(":");
  const second = text.indexOf(":", first + 1);
  if (first < 0 || second < 0) return null;
  const dimension = text.slice(0, first);
  const operator = text.slice(first + 1, second);
  const value = text.slice(second + 1);
  if (!(FILTER_DIMENSIONS as readonly string[]).includes(dimension)) return null;
  if (!(FILTER_OPERATORS as readonly string[]).includes(operator)) return null;
  if (!value || value.length > MAX_FILTER_VALUE_LENGTH) return null;
  return { dimension: dimension as FilterDimension, operator: operator as FilterOperator, value };
}

/** The `?filter=` parameter of a filter. */
export function formatFilter(filter: Filter): string {
  return `${filter.dimension}:${filter.operator}:${filter.value}`;
}

/**
 * The URL's `?filter=` parameters the stats API accepts: invalid ones and duplicates are dropped, and at most
 * {@link MAX_FILTERS} are kept, so a hand-edited URL still loads.
 */
export function validFilters(texts: readonly string[]): string[] {
  const valid = texts.filter((text) => parseFilter(text) !== null);
  return [...new Set(valid)].slice(0, MAX_FILTERS);
}

/** The `filter` of a stats request: absent without filters, so unfiltered requests stay as they were. */
export function toFilterQuery(texts: readonly string[]): { filter?: string[] } {
  const filter = validFilters(texts);
  return filter.length ? { filter } : {};
}

export const dimensionLabelKeys: Record<FilterDimension, MessageKey> = {
  page: "filters.dimension.page",
  referrer: "filters.dimension.referrer",
  source: "filters.dimension.source",
  channel: "filters.dimension.channel",
  medium: "filters.dimension.medium",
  campaign: "filters.dimension.campaign",
  term: "filters.dimension.term",
  content: "filters.dimension.content",
  country: "filters.dimension.country",
  region: "filters.dimension.region",
  city: "filters.dimension.city",
  device: "filters.dimension.device",
  browser: "filters.dimension.browser",
  os: "filters.dimension.os",
};

export const operatorLabelKeys: Record<FilterOperator, MessageKey> = {
  is: "filters.operator.is",
  is_not: "filters.operator.is_not",
  contains: "filters.operator.contains",
  does_not_contain: "filters.operator.does_not_contain",
};

const channelKeys: Record<string, MessageKey> = {
  organic_search: "acquisition.channel.organic_search",
  direct: "acquisition.channel.direct",
  referral: "acquisition.channel.referral",
  social: "acquisition.channel.social",
  email: "acquisition.channel.email",
  paid: "acquisition.channel.paid",
};

const deviceKeys: Record<string, MessageKey> = {
  desktop: "devices.desktop",
  mobile: "devices.mobile",
  tablet: "devices.tablet",
};

/** A filter's value as people read it: country codes and channel and device names spelled out. */
export function valueLabel(filter: Filter): string {
  const { dimension, operator, value } = filter;
  if (operator === "is" || operator === "is_not") {
    if (dimension === "country" || dimension === "region" || dimension === "city") return placeName(value);
    if (dimension === "channel" && channelKeys[value]) return t(channelKeys[value]);
    if (dimension === "device" && deviceKeys[value]) return t(deviceKeys[value]);
  }
  return value;
}

/** A filter as a sentence, for example "Country is Germany". */
export function filterLabel(filter: Filter): string {
  return t("filters.label", {
    dimension: t(dimensionLabelKeys[filter.dimension]),
    operator: t(operatorLabelKeys[filter.operator]),
    value: valueLabel(filter),
  });
}

<!-- Generated from contracts/openapi.yaml by contracts/scripts/api-reference.mjs: do not edit. -->

# API reference

Every request a secret [API key](api-keys.md) can make, with each parameter, the fields of the answer, an
example and the errors. For a first request, limits and tips, start with the [Stats API](stats-api.md) page.

Send the key in the `Authorization` header to `https://api.staging.open-metrics.com`:

```sh
curl "https://api.staging.open-metrics.com/api/v1/sites/SITE_ID/stats/aggregate?range=30d" \
  -H "Authorization: Bearer $OPEN_METRICS_API_KEY"
```

Errors are problem details with a `code`; each is explained under [Error codes](../problems.md).

## Stats

These need a key with the `stats:read` scope.

Analytics for one site and environment. Metric names and definitions are those of
[Metrics](../use/metrics.md); bots are excluded and every event is
counted once by `event_id`.

**Ranges** are local dates in the site's timezone, chosen with `range`:

| `range` | Local dates |
| --- | --- |
| `today` | Today, up to now |
| `yesterday` | Yesterday |
| `7d`, `30d`, `90d` | The last 7, 30 or 90 dates, including today |
| `month` | The first of this month to today |
| `last_month` | The whole previous calendar month |
| `custom` | `from` to `to`, both included; both are required |

Data older than the site's retention period (`retention_months` of the site, 24 months by
default) is never returned: a preset range that reaches further back is cut to it, and a
custom `from` cannot be earlier than that. `to` cannot be after today. The response repeats
the resolved range.
Queries that would read too much data return `422 query_too_expensive`; if ClickHouse is
unavailable they return `503 service_unavailable`.

**Comparisons.** `stats/aggregate` and `stats/timeseries` also return a comparison range's
numbers when `compare` is given, with the same metrics and filters:

| `compare` | Comparison range |
| --- | --- |
| `previous_period` | The same number of dates just before the range |
| `previous_year` | The same dates one year earlier (29 February becomes 28 February) |
| `custom` | `compare_from` to `compare_to`, both included; both are required |

The comparison covers whole dates, so `today` compares with the whole of yesterday. Like
the range, it never starts before the retention period: a comparison that starts earlier
is cut to it, and one that ends earlier is refused with `422 validation_failed` on
`compare`. A timeseries comparison has its own points, oldest first, so the n-th point of
the comparison sits next to the n-th point of the range.

**Filters** narrow every report except visitors now. Each `filter` parameter is a triple
`dimension:operator:value`, for example `country:is:DE` or `page:contains:/docs`; repeat
the parameter for more filters, all of which must match (at most 5). The dimension is one
of the breakdown dimensions, with values as `stats/breakdown` returns them (a region is
`Bavaria, DE`). The operators:

| Operator | Matches events whose value |
| --- | --- |
| `is` | equals the value; an event without a value never does |
| `is_not` | differs from the value, or that have no value |
| `contains` | contains the value, ignoring case |
| `does_not_contain` | does not contain the value, ignoring case, or that have no value |

Filters apply to events: totals, points, breakdowns and custom events count the events
that match, so the totals with `channel:is:email` equal the `email` row of the channel
breakdown. Visit metrics and pages count the visits that have at least one matching
event, with all their events. A value is at most 500 characters; everything after the
second `:` is the value, so it may contain `:`. Filtered reports are computed from the raw
events, so they are slower than unfiltered ones and can reach `422 query_too_expensive`
sooner.

### Get totals for a range {#getStatsAggregate}

`GET /api/v1/sites/{site_id}/stats/aggregate`

The numbers on the dashboard cards over the range: Pageviews, Visitors, Average daily
visitors, Custom events, Visits and Bounce rate, and also Visit duration and Views per
visit. Use `metrics` to ask for fewer.

The visit metrics count the visits (sessions) that started in the range. A visit that
goes on past the range's last day is counted whole.

| Parameter | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `site_id` | path | string (uuid) | yes | The site's ID. |
| `environment` | query | string | no | The environment to report on; `production` if omitted. An environment the site does not have returns `404`. |
| `range` | query | one of `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, `custom` | no | The range of local dates; see [Stats](#stats). With `custom`, `from` and `to` are required. Default: `30d`. |
| `from` | query | string (date) | no | First local date of a `custom` range. Not allowed with other ranges. |
| `to` | query | string (date) | no | Last local date of a `custom` range, included. Not allowed with other ranges. |
| `filter` | query | array of string | no | A filter, `dimension:operator:value`; repeat for more, all of which must match. See [Stats](#stats) for the dimensions, operators and what a filter counts. |
| `compare` | query | one of `previous_period`, `previous_year`, `custom` | no | Also return the numbers of a comparison range; see [Stats](#stats). With `custom`, `compare_from` and `compare_to` are required. |
| `compare_from` | query | string (date) | no | First local date of a `custom` comparison. Not allowed with other comparisons. |
| `compare_to` | query | string (date) | no | Last local date of a `custom` comparison, included. Not allowed with other comparisons. |
| `metrics` | query | array of one of `pageviews`, `visitors`, `average_daily_visitors`, `custom_events`, `visits`, `bounce_rate`, `visit_duration`, `views_per_visit` | no | Comma-separated metrics to return. Default all. |

**200**: The totals.

| Field | Type | Always | Description |
| --- | --- | --- | --- |
| `site_id` | string (uuid) | yes | A UUID, generated by the server. |
| `environment` | string | yes | Name of an environment of a site. Every site has `production`; others are added per site. |
| `range` | object | yes | The range the numbers are for, as resolved by the server. |
| `range.preset` | one of `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, `custom` | yes |  |
| `range.from` | string (date) | yes | First local date. |
| `range.to` | string (date) | yes | Last local date, included. |
| `range.timezone` | string | yes | The site's timezone used to resolve the dates. |
| `range.days` | integer | yes | Number of local dates in the range. Average daily visitors divides by this. |
| `results` | object | yes | One entry per requested metric. |
| `results.pageviews` | object | no |  |
| `results.pageviews.value` | integer (int64) | yes |  |
| `results.visitors` | object | no |  |
| `results.visitors.value` | integer (int64) | yes |  |
| `results.average_daily_visitors` | object | no | Visitors divided by the number of local dates, rounded to one decimal place. |
| `results.average_daily_visitors.value` | number | yes |  |
| `results.custom_events` | object | no |  |
| `results.custom_events.value` | integer (int64) | yes |  |
| `results.visits` | object | no |  |
| `results.visits.value` | integer (int64) | yes |  |
| `results.bounce_rate` | object | no | The share of visits whose only event is one pageview, from 0 to 1, rounded to three decimal places. Null without visits. |
| `results.bounce_rate.value` | number or null | yes |  |
| `results.visit_duration` | object | no | The average duration of the visits with more than one event, in seconds, rounded to the second. Single-event visits are left out. Null without such visits. |
| `results.visit_duration.value` | integer or null | yes |  |
| `results.views_per_visit` | object | no | Pageviews in visits divided by visits, rounded to two decimal places. Null without visits. |
| `results.views_per_visit.value` | number or null | yes |  |
| `comparison` | object | no | The comparison range's numbers; present only with `compare`. |
| `comparison.range` | object | yes | The range the numbers are for, as resolved by the server. |
| `comparison.range.preset` | one of `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, `custom` | yes |  |
| `comparison.range.from` | string (date) | yes | First local date. |
| `comparison.range.to` | string (date) | yes | Last local date, included. |
| `comparison.range.timezone` | string | yes | The site's timezone used to resolve the dates. |
| `comparison.range.days` | integer | yes | Number of local dates in the range. Average daily visitors divides by this. |
| `comparison.results` | object | yes | One entry per requested metric. |
| `comparison.results.pageviews` | object | no |  |
| `comparison.results.pageviews.value` | integer (int64) | yes |  |
| `comparison.results.visitors` | object | no |  |
| `comparison.results.visitors.value` | integer (int64) | yes |  |
| `comparison.results.average_daily_visitors` | object | no | Visitors divided by the number of local dates, rounded to one decimal place. |
| `comparison.results.average_daily_visitors.value` | number | yes |  |
| `comparison.results.custom_events` | object | no |  |
| `comparison.results.custom_events.value` | integer (int64) | yes |  |
| `comparison.results.visits` | object | no |  |
| `comparison.results.visits.value` | integer (int64) | yes |  |
| `comparison.results.bounce_rate` | object | no | The share of visits whose only event is one pageview, from 0 to 1, rounded to three decimal places. Null without visits. |
| `comparison.results.bounce_rate.value` | number or null | yes |  |
| `comparison.results.visit_duration` | object | no | The average duration of the visits with more than one event, in seconds, rounded to the second. Single-event visits are left out. Null without such visits. |
| `comparison.results.visit_duration.value` | integer or null | yes |  |
| `comparison.results.views_per_visit` | object | no | Pageviews in visits divided by visits, rounded to two decimal places. Null without visits. |
| `comparison.results.views_per_visit.value` | number or null | yes |  |

Example (long lists shortened):

```json
{
  "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
  "environment": "production",
  "range": {
    "preset": "30d",
    "from": "2026-11-14",
    "to": "2026-12-13",
    "timezone": "Europe/Berlin",
    "days": 30
  },
  "results": {
    "pageviews": {
      "value": 128430
    },
    "visitors": {
      "value": 48750
    },
    "average_daily_visitors": {
      "value": 1625
    },
    "custom_events": {
      "value": 9120
    },
    "visits": {
      "value": 61240
    },
    "bounce_rate": {
      "value": 0.412
    },
    "visit_duration": {
      "value": 154
    },
    "views_per_visit": {
      "value": 2.1
    }
  }
}
```

Errors:

- **400**: `bad_request`: the request could not be parsed, for example invalid JSON or an unknown query parameter.
- **401**: `unauthenticated`: no valid access token was sent, or a tracking key was used.
- **403**: `insufficient_scope`: the secret API key does not have the `stats:read` scope.
- **404**: `not_found`: the resource does not exist, or the caller is not a member of its organization.
- **422**: `validation_failed`: a query parameter is invalid, for example `from` without `range=custom`, a date outside retention, a comparison before the retention period, or `interval=hour` on a range longer than 7 days. Or `query_too_expensive`: the query would read too much data.
- **429**: `rate_limited`: too many requests from this user or API key, or too many queries of one API key at a time. Retry after `Retry-After` seconds.
- **500**: `internal_error`: an unexpected error. The body has a `request_id` and no internal details.
- **503**: `service_unavailable`: a database or the identity provider is temporarily unavailable. Retry after `Retry-After` seconds.

### Get a metric over time {#getStatsTimeseries}

`GET /api/v1/sites/{site_id}/stats/timeseries`

The traffic chart: one point per local day or hour in the range, oldest first. Every
interval in the range up to now is present, with zeros where there were no events.

- `day`: Visitors of a point is the daily unique visitors of that date.
- `hour`: Visitors of a point is the distinct visitors in that hour, so the hours of a
  day do not add up to the day. Allowed for ranges (and comparisons) of at most 7 local
  dates.

Visits and Bounce rate of a point are for the visits that started in that interval.

`start` carries the site's UTC offset at that moment. On a daylight-saving change the
repeated hour appears twice with different offsets, and the skipped hour is absent.

| Parameter | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `site_id` | path | string (uuid) | yes | The site's ID. |
| `environment` | query | string | no | The environment to report on; `production` if omitted. An environment the site does not have returns `404`. |
| `range` | query | one of `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, `custom` | no | The range of local dates; see [Stats](#stats). With `custom`, `from` and `to` are required. Default: `30d`. |
| `from` | query | string (date) | no | First local date of a `custom` range. Not allowed with other ranges. |
| `to` | query | string (date) | no | Last local date of a `custom` range, included. Not allowed with other ranges. |
| `filter` | query | array of string | no | A filter, `dimension:operator:value`; repeat for more, all of which must match. See [Stats](#stats) for the dimensions, operators and what a filter counts. |
| `compare` | query | one of `previous_period`, `previous_year`, `custom` | no | Also return the numbers of a comparison range; see [Stats](#stats). With `custom`, `compare_from` and `compare_to` are required. |
| `compare_from` | query | string (date) | no | First local date of a `custom` comparison. Not allowed with other comparisons. |
| `compare_to` | query | string (date) | no | Last local date of a `custom` comparison, included. Not allowed with other comparisons. |
| `interval` | query | one of `day`, `hour` | no | Length of each point. `hour` is allowed for ranges of at most 7 local dates. Default: `day`. |
| `metrics` | query | array of one of `pageviews`, `visitors`, `custom_events`, `visits`, `bounce_rate` | no | Comma-separated metrics to return. Default all. |

**200**: The points.

| Field | Type | Always | Description |
| --- | --- | --- | --- |
| `site_id` | string (uuid) | yes | A UUID, generated by the server. |
| `environment` | string | yes | Name of an environment of a site. Every site has `production`; others are added per site. |
| `range` | object | yes | The range the numbers are for, as resolved by the server. |
| `range.preset` | one of `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, `custom` | yes |  |
| `range.from` | string (date) | yes | First local date. |
| `range.to` | string (date) | yes | Last local date, included. |
| `range.timezone` | string | yes | The site's timezone used to resolve the dates. |
| `range.days` | integer | yes | Number of local dates in the range. Average daily visitors divides by this. |
| `interval` | one of `day`, `hour` | yes |  |
| `points` | array of object | yes |  |
| `points[].start` | string (date-time) | yes | Start of the interval in the site's local time, with its UTC offset. |
| `points[].pageviews` | integer (int64) | no |  |
| `points[].visitors` | integer (int64) | no |  |
| `points[].custom_events` | integer (int64) | no |  |
| `points[].visits` | integer (int64) | no |  |
| `points[].bounce_rate` | number | no | The share of the interval's visits whose only event is one pageview, from 0 to 1, rounded to three decimal places. Absent for an interval without visits. |
| `comparison` | object | no | The comparison range's points, oldest first; present only with `compare`. |
| `comparison.range` | object | yes | The range the numbers are for, as resolved by the server. |
| `comparison.range.preset` | one of `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, `custom` | yes |  |
| `comparison.range.from` | string (date) | yes | First local date. |
| `comparison.range.to` | string (date) | yes | Last local date, included. |
| `comparison.range.timezone` | string | yes | The site's timezone used to resolve the dates. |
| `comparison.range.days` | integer | yes | Number of local dates in the range. Average daily visitors divides by this. |
| `comparison.points` | array of object | yes |  |
| `comparison.points[].start` | string (date-time) | yes | Start of the interval in the site's local time, with its UTC offset. |
| `comparison.points[].pageviews` | integer (int64) | no |  |
| `comparison.points[].visitors` | integer (int64) | no |  |
| `comparison.points[].custom_events` | integer (int64) | no |  |
| `comparison.points[].visits` | integer (int64) | no |  |
| `comparison.points[].bounce_rate` | number | no | The share of the interval's visits whose only event is one pageview, from 0 to 1, rounded to three decimal places. Absent for an interval without visits. |

Example (long lists shortened):

```json
{
  "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
  "environment": "production",
  "range": {
    "preset": "custom",
    "from": "2026-12-11",
    "to": "2026-12-13",
    "timezone": "Europe/Berlin",
    "days": 3
  },
  "interval": "day",
  "points": [
    {
      "start": "2026-12-11T00:00:00+01:00",
      "pageviews": 4310,
      "visitors": 1702,
      "custom_events": 301,
      "visits": 2051,
      "bounce_rate": 0.398
    },
    {
      "start": "2026-12-12T00:00:00+01:00",
      "pageviews": 3988,
      "visitors": 1588,
      "custom_events": 276,
      "visits": 1903,
      "bounce_rate": 0.421
    },
    {
      "start": "2026-12-13T00:00:00+01:00",
      "pageviews": 1204,
      "visitors": 611,
      "custom_events": 88,
      "visits": 702,
      "bounce_rate": 0.437
    }
  ]
}
```

Errors:

- **400**: `bad_request`: the request could not be parsed, for example invalid JSON or an unknown query parameter.
- **401**: `unauthenticated`: no valid access token was sent, or a tracking key was used.
- **403**: `insufficient_scope`: the secret API key does not have the `stats:read` scope.
- **404**: `not_found`: the resource does not exist, or the caller is not a member of its organization.
- **422**: `validation_failed`: a query parameter is invalid, for example `from` without `range=custom`, a date outside retention, a comparison before the retention period, or `interval=hour` on a range longer than 7 days. Or `query_too_expensive`: the query would read too much data.
- **429**: `rate_limited`: too many requests from this user or API key, or too many queries of one API key at a time. Retry after `Retry-After` seconds.
- **500**: `internal_error`: an unexpected error. The body has a `request_id` and no internal details.
- **503**: `service_unavailable`: a database or the identity provider is temporarily unavailable. Retry after `Retry-After` seconds.

### Get top values of a dimension {#getStatsBreakdown}

`GET /api/v1/sites/{site_id}/stats/breakdown`

The breakdown cards: Pageviews and Visitors grouped by one dimension, counted over
pageview events. Rows are sorted by Visitors, then Pageviews, both descending, then by
value. Each row counts on its own: a visitor who used two browsers on one day appears
in both rows, so rows do not add up to the total.

| `dimension` | `value` | `null` means |
| --- | --- | --- |
| `page` | URL path without query string, for example `/pricing` | never null |
| `referrer` | Hostname of the referring page | No referrer (direct) |
| `source` | `utm_source` if the URL had one, otherwise the referrer hostname | Direct |
| `channel` | `paid`, `email`, `social`, `organic_search`, `referral` or `direct`, classified when the event is received (see the metric glossary) | never null |
| `medium` | `utm_medium` | The URL had none |
| `campaign` | `utm_campaign` | The URL had none |
| `term` | `utm_term` | The URL had none |
| `content` | `utm_content` | The URL had none |
| `country` | ISO 3166-1 alpha-2 code, for example `DE` | Unknown |
| `region` | English name of the region (state, province) and the country code, for example `Bavaria, DE` | Unknown, or the server has no city-level GeoIP database |
| `city` | English name of the city, its region and the country code, for example `Munich, Bavaria, DE` | Unknown, or the server has no city-level GeoIP database |
| `device` | `desktop`, `mobile` or `tablet` | Unknown |
| `browser` | Browser name, for example `Firefox` | Unknown |
| `os` | Operating system name, for example `Android` | Unknown |

The pageview's own hostname is excluded from `referrer` and `source`, so internal
navigation does not show up as a source.

Region and city come from the visitor's IP address and are approximate: often the
location of the network provider rather than the visitor (see the privacy documentation).

A site's location precision (`updateSitePrivacy`) can stop region and city from being
stored. A breakdown by a dimension the site no longer collects has `not_collected: true`;
its rows hold only events stored before the change.

With `count=visits` (only for `channel`, `source`, `medium`, `campaign`, `term` and
`content`), visits are grouped instead of pageviews: each visit that started in the range
counts once, under the value of its first event, so a visit that arrives from a search engine
and then opens more pages counts only under Organic search. Rows then also have `visits`,
`visitors` are the visitors of those visits (per day, as for the totals) and `pageviews` all
pageviews of those visits; rows are sorted by Visits, then Visitors, both descending, then by
value, and add up to the totals. With filters, a visit counts if one of its events matches
them.

| Parameter | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `site_id` | path | string (uuid) | yes | The site's ID. |
| `environment` | query | string | no | The environment to report on; `production` if omitted. An environment the site does not have returns `404`. |
| `range` | query | one of `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, `custom` | no | The range of local dates; see [Stats](#stats). With `custom`, `from` and `to` are required. Default: `30d`. |
| `from` | query | string (date) | no | First local date of a `custom` range. Not allowed with other ranges. |
| `to` | query | string (date) | no | Last local date of a `custom` range, included. Not allowed with other ranges. |
| `filter` | query | array of string | no | A filter, `dimension:operator:value`; repeat for more, all of which must match. See [Stats](#stats) for the dimensions, operators and what a filter counts. |
| `dimension` | query | one of `page`, `referrer`, `source`, `channel`, `medium`, `campaign`, `term`, `content`, `country`, `region`, `city`, `device`, `browser`, `os` | yes | The dimension to group by. |
| `count` | query | one of `pageviews`, `visits` | no | What is grouped: `pageviews` (the default), or `visits` by the value of their first event, for the acquisition dimensions only (see the description). Another dimension with `visits` is refused with `validation_failed`. Default: `pageviews`. |
| `limit` | query | integer | no | Maximum number of rows on the page. Default: `10`. |
| `cursor` | query | string | no | The `next_cursor` of the previous page. Omit it for the first page. |

**200**: One page of rows.

| Field | Type | Always | Description |
| --- | --- | --- | --- |
| `site_id` | string (uuid) | yes | A UUID, generated by the server. |
| `environment` | string | yes | Name of an environment of a site. Every site has `production`; others are added per site. |
| `range` | object | yes | The range the numbers are for, as resolved by the server. |
| `range.preset` | one of `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, `custom` | yes |  |
| `range.from` | string (date) | yes | First local date. |
| `range.to` | string (date) | yes | Last local date, included. |
| `range.timezone` | string | yes | The site's timezone used to resolve the dates. |
| `range.days` | integer | yes | Number of local dates in the range. Average daily visitors divides by this. |
| `dimension` | one of `page`, `referrer`, `source`, `channel`, `medium`, `campaign`, `term`, `content`, `country`, `region`, `city`, `device`, `browser`, `os` | yes | A dimension of the breakdown; the values are explained on `getStatsBreakdown`. |
| `not_collected` | boolean | no | Present and `true` when the site no longer stores this dimension (`region` or `city`, by its location precision); the rows then hold only events stored before the change. |
| `rows` | array of object | yes |  |
| `rows[].value` | string or null | yes | The dimension value, or null for none or unknown (see `getStatsBreakdown`). |
| `rows[].visitors` | integer (int64) | yes |  |
| `rows[].pageviews` | integer (int64) | yes |  |
| `rows[].visits` | integer (int64) | no | With `count=visits`, the visits that started with this value; absent otherwise. |
| `next_cursor` | string or null | yes | Pass as `cursor` to get the next page; null on the last page. |

Example (long lists shortened):

```json
{
  "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
  "environment": "production",
  "range": {
    "preset": "7d",
    "from": "2026-12-07",
    "to": "2026-12-13",
    "timezone": "Europe/Berlin",
    "days": 7
  },
  "dimension": "page",
  "rows": [
    {
      "value": "/",
      "visitors": 6120,
      "pageviews": 9840
    },
    {
      "value": "/pricing",
      "visitors": 2210,
      "pageviews": 2731
    }
  ],
  "next_cursor": "eyJyIjoyLCJ2IjoiL3ByaWNpbmcifQ"
}
```

Errors:

- **400**: `bad_request`: the request could not be parsed, for example invalid JSON or an unknown query parameter.
- **401**: `unauthenticated`: no valid access token was sent, or a tracking key was used.
- **403**: `insufficient_scope`: the secret API key does not have the `stats:read` scope.
- **404**: `not_found`: the resource does not exist, or the caller is not a member of its organization.
- **422**: `validation_failed`: a query parameter is invalid, for example `from` without `range=custom`, a date outside retention, a comparison before the retention period, or `interval=hour` on a range longer than 7 days. Or `query_too_expensive`: the query would read too much data.
- **429**: `rate_limited`: too many requests from this user or API key, or too many queries of one API key at a time. Retry after `Retry-After` seconds.
- **500**: `internal_error`: an unexpected error. The body has a `request_id` and no internal details.
- **503**: `service_unavailable`: a database or the identity provider is temporarily unavailable. Retry after `Retry-After` seconds.

### Get custom events by name {#getStatsEvents}

`GET /api/v1/sites/{site_id}/stats/events`

The Events page: Custom events and Visitors grouped by event name, for every name other
than `pageview`. Rows are sorted by Custom events, then Visitors, both descending, then
by name. Each row counts on its own: a visitor who sent two event names on one day
appears in both rows, so rows do not add up to the total.

| Parameter | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `site_id` | path | string (uuid) | yes | The site's ID. |
| `environment` | query | string | no | The environment to report on; `production` if omitted. An environment the site does not have returns `404`. |
| `range` | query | one of `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, `custom` | no | The range of local dates; see [Stats](#stats). With `custom`, `from` and `to` are required. Default: `30d`. |
| `from` | query | string (date) | no | First local date of a `custom` range. Not allowed with other ranges. |
| `to` | query | string (date) | no | Last local date of a `custom` range, included. Not allowed with other ranges. |
| `filter` | query | array of string | no | A filter, `dimension:operator:value`; repeat for more, all of which must match. See [Stats](#stats) for the dimensions, operators and what a filter counts. |
| `limit` | query | integer | no | Maximum number of rows on the page. Default: `10`. |
| `cursor` | query | string | no | The `next_cursor` of the previous page. Omit it for the first page. |

**200**: One page of rows.

| Field | Type | Always | Description |
| --- | --- | --- | --- |
| `site_id` | string (uuid) | yes | A UUID, generated by the server. |
| `environment` | string | yes | Name of an environment of a site. Every site has `production`; others are added per site. |
| `range` | object | yes | The range the numbers are for, as resolved by the server. |
| `range.preset` | one of `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, `custom` | yes |  |
| `range.from` | string (date) | yes | First local date. |
| `range.to` | string (date) | yes | Last local date, included. |
| `range.timezone` | string | yes | The site's timezone used to resolve the dates. |
| `range.days` | integer | yes | Number of local dates in the range. Average daily visitors divides by this. |
| `rows` | array of object | yes |  |
| `rows[].name` | string | yes | The event name, as sent by the tracker or SDK (tracking protocol, `name`). |
| `rows[].custom_events` | integer (int64) | yes | Distinct events with this name. |
| `rows[].visitors` | integer (int64) | yes |  |
| `next_cursor` | string or null | yes | Pass as `cursor` to get the next page; null on the last page. |

Example (long lists shortened):

```json
{
  "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
  "environment": "production",
  "range": {
    "preset": "30d",
    "from": "2026-11-14",
    "to": "2026-12-13",
    "timezone": "Europe/Berlin",
    "days": 30
  },
  "rows": [
    {
      "name": "signup",
      "custom_events": 412,
      "visitors": 398
    },
    {
      "name": "button_click",
      "custom_events": 120,
      "visitors": 77
    }
  ],
  "next_cursor": null
}
```

Errors:

- **400**: `bad_request`: the request could not be parsed, for example invalid JSON or an unknown query parameter.
- **401**: `unauthenticated`: no valid access token was sent, or a tracking key was used.
- **403**: `insufficient_scope`: the secret API key does not have the `stats:read` scope.
- **404**: `not_found`: the resource does not exist, or the caller is not a member of its organization.
- **422**: `validation_failed`: a query parameter is invalid, for example `from` without `range=custom`, a date outside retention, a comparison before the retention period, or `interval=hour` on a range longer than 7 days. Or `query_too_expensive`: the query would read too much data.
- **429**: `rate_limited`: too many requests from this user or API key, or too many queries of one API key at a time. Retry after `Retry-After` seconds.
- **500**: `internal_error`: an unexpected error. The body has a `request_id` and no internal details.
- **503**: `service_unavailable`: a database or the identity provider is temporarily unavailable. Retry after `Retry-After` seconds.

### Get entry pages, exit pages, time on page and scroll depth {#getStatsPages}

`GET /api/v1/sites/{site_id}/stats/pages`

Reports → Engagement: the pages of the visits that started in the range (see the metric
glossary). For each page:

- `entries`: visits whose first pageview was this page;
- `bounce_rate`: the share of those visits that bounced, null without entries;
- `exits`: visits whose last pageview was this page;
- `pageviews`: pageviews of this page in those visits;
- `time_on_page`: the average time in whole seconds from a pageview of this page to the
  next pageview of the same visit, over the pageviews that have one; null if none has;
- `scroll_depth`: the average of the deepest `scroll_depth` each visit that viewed this
  page reached on it, in percent (a visit without one counts as 0); null if no visit has
  one, as on a site that does not track scroll depth.

A visit without a pageview has no entry or exit page. Rows are sorted by `sort`
descending, then by pageviews descending, then by page.

| Parameter | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `site_id` | path | string (uuid) | yes | The site's ID. |
| `environment` | query | string | no | The environment to report on; `production` if omitted. An environment the site does not have returns `404`. |
| `range` | query | one of `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, `custom` | no | The range of local dates; see [Stats](#stats). With `custom`, `from` and `to` are required. Default: `30d`. |
| `from` | query | string (date) | no | First local date of a `custom` range. Not allowed with other ranges. |
| `to` | query | string (date) | no | Last local date of a `custom` range, included. Not allowed with other ranges. |
| `filter` | query | array of string | no | A filter, `dimension:operator:value`; repeat for more, all of which must match. See [Stats](#stats) for the dimensions, operators and what a filter counts. |
| `sort` | query | one of `entries`, `exits`, `pageviews` | no | The column to sort by. Default: `entries`. |
| `limit` | query | integer | no | Maximum number of rows on the page. Default: `10`. |
| `cursor` | query | string | no | The `next_cursor` of the previous page. Omit it for the first page. |

**200**: One page of rows.

| Field | Type | Always | Description |
| --- | --- | --- | --- |
| `site_id` | string (uuid) | yes | A UUID, generated by the server. |
| `environment` | string | yes | Name of an environment of a site. Every site has `production`; others are added per site. |
| `range` | object | yes | The range the numbers are for, as resolved by the server. |
| `range.preset` | one of `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, `custom` | yes |  |
| `range.from` | string (date) | yes | First local date. |
| `range.to` | string (date) | yes | Last local date, included. |
| `range.timezone` | string | yes | The site's timezone used to resolve the dates. |
| `range.days` | integer | yes | Number of local dates in the range. Average daily visitors divides by this. |
| `sort` | one of `entries`, `exits`, `pageviews` | yes | The column of `getStatsPages` to sort by. |
| `rows` | array of object | yes |  |
| `rows[].page` | string | yes | URL path without query string, for example `/pricing`. |
| `rows[].entries` | integer (int64) | yes | Visits whose first pageview was this page. |
| `rows[].bounce_rate` | number or null | yes | Share of the entries that bounced, to three decimal places; null without entries. |
| `rows[].exits` | integer (int64) | yes | Visits whose last pageview was this page. |
| `rows[].pageviews` | integer (int64) | yes | Pageviews of this page in the visits. |
| `rows[].time_on_page` | integer or null | yes | Average seconds to the next pageview of the same visit; null if no pageview has one. |
| `rows[].scroll_depth` | integer or null | yes | Average of the deepest `scroll_depth` the visits that viewed this page reached on it, in whole percent; a visit without one on the page counts as 0. Null if no visit has a `scroll_depth` event on the page, as when the site does not track scroll depth (`data-scroll`). |
| `next_cursor` | string or null | yes | Pass as `cursor` to get the next page; null on the last page. |

Example (long lists shortened):

```json
{
  "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
  "environment": "production",
  "range": {
    "preset": "7d",
    "from": "2026-12-07",
    "to": "2026-12-13",
    "timezone": "Europe/Berlin",
    "days": 7
  },
  "sort": "entries",
  "rows": [
    {
      "page": "/",
      "entries": 3410,
      "bounce_rate": 0.412,
      "exits": 1980,
      "pageviews": 5230,
      "time_on_page": 48,
      "scroll_depth": 46
    },
    {
      "page": "/pricing",
      "entries": 640,
      "bounce_rate": 0.305,
      "exits": 1120,
      "pageviews": 2731,
      "time_on_page": 71,
      "scroll_depth": 68
    }
  ],
  "next_cursor": "eyJyIjoyLCJ2IjoiL3ByaWNpbmcifQ"
}
```

Errors:

- **400**: `bad_request`: the request could not be parsed, for example invalid JSON or an unknown query parameter.
- **401**: `unauthenticated`: no valid access token was sent, or a tracking key was used.
- **403**: `insufficient_scope`: the secret API key does not have the `stats:read` scope.
- **404**: `not_found`: the resource does not exist, or the caller is not a member of its organization.
- **422**: `validation_failed`: a query parameter is invalid, for example `from` without `range=custom`, a date outside retention, a comparison before the retention period, or `interval=hour` on a range longer than 7 days. Or `query_too_expensive`: the query would read too much data.
- **429**: `rate_limited`: too many requests from this user or API key, or too many queries of one API key at a time. Retry after `Retry-After` seconds.
- **500**: `internal_error`: an unexpected error. The body has a `request_id` and no internal details.
- **503**: `service_unavailable`: a database or the identity provider is temporarily unavailable. Retry after `Retry-After` seconds.

### Get visitors right now {#getStatsRealtime}

`GET /api/v1/sites/{site_id}/stats/realtime`

Visitors now: distinct visitors with at least one event in the last 5 minutes. The
result is cached for up to 10 seconds; poll at most every 10 seconds.

| Parameter | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `site_id` | path | string (uuid) | yes | The site's ID. |
| `environment` | query | string | no | The environment to report on; `production` if omitted. An environment the site does not have returns `404`. |

**200**: The current number.

| Field | Type | Always | Description |
| --- | --- | --- | --- |
| `visitors_now` | integer (int64) | yes | Distinct visitors with at least one event in the window. |
| `window_minutes` | `5` | yes | Length of the window. Always 5 in Phase 1. |
| `as_of` | string (date-time) | yes | End of the window. |

Example (long lists shortened):

```json
{
  "visitors_now": 7,
  "window_minutes": 5,
  "as_of": "2026-12-13T11:02:50Z"
}
```

Errors:

- **400**: `bad_request`: the request could not be parsed, for example invalid JSON or an unknown query parameter.
- **401**: `unauthenticated`: no valid access token was sent, or a tracking key was used.
- **403**: `insufficient_scope`: the secret API key does not have the `stats:read` scope.
- **404**: `not_found`: the resource does not exist, or the caller is not a member of its organization.
- **422**: `validation_failed`: a query parameter is invalid, for example an expired cursor or a limit above 100.
- **429**: `rate_limited`: too many requests from this user or API key, or too many queries of one API key at a time. Retry after `Retry-After` seconds.
- **500**: `internal_error`: an unexpected error. The body has a `request_id` and no internal details.
- **503**: `service_unavailable`: a database or the identity provider is temporarily unavailable. Retry after `Retry-After` seconds.

### Get the live activity {#getStatsLive}

`GET /api/v1/sites/{site_id}/stats/live`

What is happening on the site now: visitors now (distinct visitors with an event in the
last 5 minutes, as in `stats/realtime`), and for the last 30 minutes the pageviews and
visitors of each minute, the top 10 pages and the top 10 sources by visitors. Bots and
repeated events are left out, as in every report. With filters, every number counts the
events that match them, as the breakdowns do: visitors now and each minute's visitors are
the visitors with a matching event, and the pages and sources count the matching
pageviews. The result is cached for up to 5 seconds; poll at most every 5 seconds.

| Parameter | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `site_id` | path | string (uuid) | yes | The site's ID. |
| `environment` | query | string | no | The environment to report on; `production` if omitted. An environment the site does not have returns `404`. |
| `filter` | query | array of string | no | A filter, `dimension:operator:value`; repeat for more, all of which must match. See [Stats](#stats) for the dimensions, operators and what a filter counts. |

**200**: The live activity.

| Field | Type | Always | Description |
| --- | --- | --- | --- |
| `visitors_now` | integer (int64) | yes | Distinct visitors with at least one event in the last `window_minutes`. |
| `window_minutes` | `5` | yes | Length of the window of `visitors_now`. |
| `recent_minutes` | `30` | yes | Length of the window of `minutes`, `pages` and `sources`. |
| `as_of` | string (date-time) | yes | End of both windows. |
| `minutes` | array of object | yes | Every minute of the last `recent_minutes`, oldest first; the last one is the minute of `as_of`, so it is still running. |
| `minutes[].minute` | string (date-time) | yes | Start of the minute. |
| `minutes[].pageviews` | integer (int64) | yes |  |
| `minutes[].visitors` | integer (int64) | yes | Distinct visitors with an event in the minute. |
| `pages` | array of object | yes | The pages with the most visitors in the last `recent_minutes`, at most 10. |
| `pages[].page` | string | yes | The pathname. |
| `pages[].visitors` | integer (int64) | yes |  |
| `pages[].pageviews` | integer (int64) | yes |  |
| `sources` | array of object | yes | The sources with the most visitors in the last `recent_minutes`, at most 10, as the `source` dimension of `stats/breakdown`; `null` is direct traffic. |
| `sources[].source` | string or null | yes | The UTM source or referring domain; `null` for direct traffic. |
| `sources[].visitors` | integer (int64) | yes |  |

Example (long lists shortened):

```json
{
  "visitors_now": 7,
  "window_minutes": 5,
  "recent_minutes": 30,
  "as_of": "2026-12-13T11:02:50Z",
  "minutes": [
    {
      "minute": "2026-12-13T10:33:00Z",
      "pageviews": 3,
      "visitors": 2
    },
    {
      "minute": "2026-12-13T10:34:00Z",
      "pageviews": 5,
      "visitors": 3
    },
    {
      "minute": "2026-12-13T10:35:00Z",
      "pageviews": 2,
      "visitors": 2
    }
  ],
  "pages": [
    {
      "page": "/",
      "visitors": 18,
      "pageviews": 26
    },
    {
      "page": "/pricing",
      "visitors": 9,
      "pageviews": 12
    },
    {
      "page": "/blog/launch",
      "visitors": 6,
      "pageviews": 7
    }
  ],
  "sources": [
    {
      "source": null,
      "visitors": 14
    },
    {
      "source": "google.com",
      "visitors": 11
    },
    {
      "source": "newsletter",
      "visitors": 4
    }
  ]
}
```

Errors:

- **400**: `bad_request`: the request could not be parsed, for example invalid JSON or an unknown query parameter.
- **401**: `unauthenticated`: no valid access token was sent, or a tracking key was used.
- **403**: `insufficient_scope`: the secret API key does not have the `stats:read` scope.
- **404**: `not_found`: the resource does not exist, or the caller is not a member of its organization.
- **422**: `validation_failed`: a query parameter is invalid, for example an expired cursor or a limit above 100.
- **429**: `rate_limited`: too many requests from this user or API key, or too many queries of one API key at a time. Retry after `Retry-After` seconds.
- **500**: `internal_error`: an unexpected error. The body has a `request_id` and no internal details.
- **503**: `service_unavailable`: a database or the identity provider is temporarily unavailable. Retry after `Retry-After` seconds.

### Get the conversions of each goal {#getStatsConversions}

`GET /api/v1/sites/{site_id}/stats/conversions`

For each goal of the site (see the Goals tag), in the order of the goal list:

- `conversions`: the visits (or visitors, as the goal's `count_by` says) in the range
  with at least one event that completes the goal. A visit counts on the date it started.
- `total`: all visits (or visitors) in the range, the denominator;
- `conversion_rate`: conversions ÷ total, from 0 to 1, rounded to three decimal places;
  null when `total` is 0.

Filters narrow both numbers: the event that completes the goal must then also match the
filters, and the total counts only the visits (or visitors) with an event that matches
them. Conversions read the raw events, never rollups. A site without goals gets an empty
list. With `compare`, `comparison` has the same numbers for the comparison range, per goal,
filtered the same way.

| Parameter | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `site_id` | path | string (uuid) | yes | The site's ID. |
| `environment` | query | string | no | The environment to report on; `production` if omitted. An environment the site does not have returns `404`. |
| `range` | query | one of `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, `custom` | no | The range of local dates; see [Stats](#stats). With `custom`, `from` and `to` are required. Default: `30d`. |
| `from` | query | string (date) | no | First local date of a `custom` range. Not allowed with other ranges. |
| `to` | query | string (date) | no | Last local date of a `custom` range, included. Not allowed with other ranges. |
| `filter` | query | array of string | no | A filter, `dimension:operator:value`; repeat for more, all of which must match. See [Stats](#stats) for the dimensions, operators and what a filter counts. |
| `compare` | query | one of `previous_period`, `previous_year`, `custom` | no | Also return the numbers of a comparison range; see [Stats](#stats). With `custom`, `compare_from` and `compare_to` are required. |
| `compare_from` | query | string (date) | no | First local date of a `custom` comparison. Not allowed with other comparisons. |
| `compare_to` | query | string (date) | no | Last local date of a `custom` comparison, included. Not allowed with other comparisons. |

**200**: The conversions of each goal.

| Field | Type | Always | Description |
| --- | --- | --- | --- |
| `site_id` | string (uuid) | yes | A UUID, generated by the server. |
| `environment` | string | yes | Name of an environment of a site. Every site has `production`; others are added per site. |
| `range` | object | yes | The range the numbers are for, as resolved by the server. |
| `range.preset` | one of `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, `custom` | yes |  |
| `range.from` | string (date) | yes | First local date. |
| `range.to` | string (date) | yes | Last local date, included. |
| `range.timezone` | string | yes | The site's timezone used to resolve the dates. |
| `range.days` | integer | yes | Number of local dates in the range. Average daily visitors divides by this. |
| `reporting_currency` | one of `EUR`, `AUD`, `BRL`, `CAD`, `CHF`, `CNY`, `CZK`, `DKK`, `GBP`, `HKD`, `HUF`, `IDR`, `ILS`, `INR`, `ISK`, `JPY`, `KRW`, `MXN`, `MYR`, `NOK`, `NZD`, `PHP`, `PLN`, `RON`, `SEK`, `SGD`, `THB`, `TRY`, `USD`, `ZAR` | yes | The site's reporting currency, in which the revenue goals' `revenue` is given. |
| `goals` | array of object | yes |  |
| `goals[].goal_id` | string (uuid) | yes | A UUID, generated by the server. |
| `goals[].name` | string | yes | 1 to 60 characters, not only spaces; leading and trailing spaces are removed. |
| `goals[].type` | one of `pageview`, `event`, `revenue` | yes | What completes the goal (see the Goals tag). |
| `goals[].count_by` | one of `visits`, `visitors` | yes | Whether a conversion is a visit or a visitor. |
| `goals[].conversions` | integer (int64) | yes | Visits (or visitors) that completed the goal. |
| `goals[].total` | integer (int64) | yes | All visits (or visitors) in the range. |
| `goals[].conversion_rate` | number or null | yes | Conversions ÷ total, from 0 to 1, rounded to three decimal places; null when total is 0. |
| `goals[].revenue` | string or null | yes | For a revenue goal, the revenue of the events that completed it (not refunds), in the reporting currency, converted as `getStatsRevenue` converts it; null for other goals. |
| `comparison` | object | no | The comparison range's conversions, in the order of `goals`; present only with `compare`. |
| `comparison.range` | object | yes | The range the numbers are for, as resolved by the server. |
| `comparison.range.preset` | one of `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, `custom` | yes |  |
| `comparison.range.from` | string (date) | yes | First local date. |
| `comparison.range.to` | string (date) | yes | Last local date, included. |
| `comparison.range.timezone` | string | yes | The site's timezone used to resolve the dates. |
| `comparison.range.days` | integer | yes | Number of local dates in the range. Average daily visitors divides by this. |
| `comparison.goals` | array of object | yes |  |
| `comparison.goals[].goal_id` | string (uuid) | yes | A UUID, generated by the server. |
| `comparison.goals[].conversions` | integer (int64) | yes | Visits (or visitors) of the comparison range that completed the goal. |
| `comparison.goals[].total` | integer (int64) | yes | All visits (or visitors) in the comparison range. |
| `comparison.goals[].conversion_rate` | number or null | yes | Conversions ÷ total, from 0 to 1, rounded to three decimal places; null when total is 0. |
| `comparison.goals[].revenue` | string or null | yes | For a revenue goal, the revenue of the events that completed it (not refunds), in the reporting currency, converted as `getStatsRevenue` converts it; null for other goals. |

Example (long lists shortened):

```json
{
  "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
  "environment": "production",
  "range": {
    "preset": "30d",
    "from": "2026-11-14",
    "to": "2026-12-13",
    "timezone": "Europe/Berlin",
    "days": 30
  },
  "reporting_currency": "EUR",
  "goals": [
    {
      "goal_id": "0193ba21-6f7a-7b8c-9d0e-2f3a4b5c6d7e",
      "name": "Saw pricing",
      "type": "pageview",
      "count_by": "visitors",
      "conversions": 6420,
      "total": 48750,
      "conversion_rate": 0.132,
      "revenue": null
    },
    {
      "goal_id": "0193ba20-5e6f-7a8b-9c0d-1e2f3a4b5c6d",
      "name": "Signup",
      "type": "event",
      "count_by": "visits",
      "conversions": 1290,
      "total": 61200,
      "conversion_rate": 0.021,
      "revenue": null
    }
  ]
}
```

Errors:

- **400**: `bad_request`: the request could not be parsed, for example invalid JSON or an unknown query parameter.
- **401**: `unauthenticated`: no valid access token was sent, or a tracking key was used.
- **403**: `insufficient_scope`: the secret API key does not have the `stats:read` scope.
- **404**: `not_found`: the resource does not exist, or the caller is not a member of its organization.
- **422**: `validation_failed`: a query parameter is invalid, for example `from` without `range=custom`, a date outside retention, a comparison before the retention period, or `interval=hour` on a range longer than 7 days. Or `query_too_expensive`: the query would read too much data.
- **429**: `rate_limited`: too many requests from this user or API key, or too many queries of one API key at a time. Retry after `Retry-After` seconds.
- **500**: `internal_error`: an unexpected error. The body has a `request_id` and no internal details.
- **503**: `service_unavailable`: a database or the identity provider is temporarily unavailable. Retry after `Retry-After` seconds.

### Get the revenue in the site's reporting currency {#getStatsRevenue}

`GET /api/v1/sites/{site_id}/stats/revenue`

Revenue of the events in the range that carry `revenue`, duplicates removed
and bots left out:

- `refunds`: the amounts of the events named `refund` and the negative amounts of other
  events, as positive amounts, on the refund's date;
- `gross`: the other amounts;
- `net`: gross − refunds.

Amounts are stored in their original currency and converted to the site's
`reporting_currency` when the report is made, at the European Central Bank's euro reference
rate of each event's local date (or of the last earlier date with rates, up to 7 days
before). `rates` says which rates were used. An amount without such a rate is not in the
converted amounts; `currencies` lists the totals in every original currency and how many
events were left out. Revenue figures are analytics, not accounting records.

Filters narrow the events: an event with revenue counts only if it matches them. With
`compare`, `comparison` has the totals of the comparison range, filtered and converted the
same way.

| Parameter | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `site_id` | path | string (uuid) | yes | The site's ID. |
| `environment` | query | string | no | The environment to report on; `production` if omitted. An environment the site does not have returns `404`. |
| `range` | query | one of `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, `custom` | no | The range of local dates; see [Stats](#stats). With `custom`, `from` and `to` are required. Default: `30d`. |
| `from` | query | string (date) | no | First local date of a `custom` range. Not allowed with other ranges. |
| `to` | query | string (date) | no | Last local date of a `custom` range, included. Not allowed with other ranges. |
| `filter` | query | array of string | no | A filter, `dimension:operator:value`; repeat for more, all of which must match. See [Stats](#stats) for the dimensions, operators and what a filter counts. |
| `compare` | query | one of `previous_period`, `previous_year`, `custom` | no | Also return the numbers of a comparison range; see [Stats](#stats). With `custom`, `compare_from` and `compare_to` are required. |
| `compare_from` | query | string (date) | no | First local date of a `custom` comparison. Not allowed with other comparisons. |
| `compare_to` | query | string (date) | no | Last local date of a `custom` comparison, included. Not allowed with other comparisons. |

**200**: The revenue of the range.

| Field | Type | Always | Description |
| --- | --- | --- | --- |
| `site_id` | string (uuid) | yes | A UUID, generated by the server. |
| `environment` | string | yes | Name of an environment of a site. Every site has `production`; others are added per site. |
| `range` | object | yes | The range the numbers are for, as resolved by the server. |
| `range.preset` | one of `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, `custom` | yes |  |
| `range.from` | string (date) | yes | First local date. |
| `range.to` | string (date) | yes | Last local date, included. |
| `range.timezone` | string | yes | The site's timezone used to resolve the dates. |
| `range.days` | integer | yes | Number of local dates in the range. Average daily visitors divides by this. |
| `reporting_currency` | one of `EUR`, `AUD`, `BRL`, `CAD`, `CHF`, `CNY`, `CZK`, `DKK`, `GBP`, `HKD`, `HUF`, `IDR`, `ILS`, `INR`, `ISK`, `JPY`, `KRW`, `MXN`, `MYR`, `NOK`, `NZD`, `PHP`, `PLN`, `RON`, `SEK`, `SGD`, `THB`, `TRY`, `USD`, `ZAR` | yes | The currency a site's revenue is reported in (ISO 4217): the euro or one of the currencies of the European Central Bank's euro reference rates, which revenue is converted with. |
| `gross` | string | yes | Revenue of the events that are not refunds, in the reporting currency. |
| `refunds` | string | yes | Refunds in the reporting currency: the amounts of the events named `refund` and the negative amounts of other events, as positive amounts. |
| `net` | string | yes | Gross revenue − refunds. |
| `revenue_events` | integer (int64) | yes | Events with revenue that are not refunds, in any currency. |
| `refund_events` | integer (int64) | yes | Refunds (events named `refund`, and negative amounts), in any currency. |
| `rates` | object or null | yes | The reference rates the amounts were converted with; null when no amount needed a conversion (all of them were in the reporting currency, or there were none). |
| `rates.source` | one of `ecb` | yes |  |
| `rates.first_date` | string (date) | yes | The earliest date of a rate used. |
| `rates.last_date` | string (date) | yes | The latest date of a rate used. |
| `currencies` | array of object | yes | The totals in each original currency, sorted by currency code. |
| `currencies[].currency` | string | yes | The ISO 4217 code the events were sent with. |
| `currencies[].gross` | string | yes | An amount of money as a decimal string, for example `"1234.50"`; negative for a net revenue below zero. Converted amounts are rounded to the reporting currency's minor unit (two decimal places for most currencies, none for `JPY`, `KRW`, `ISK` and `IDR`...). Amounts in an original currency are exact. |
| `currencies[].refunds` | string | yes | An amount of money as a decimal string, for example `"1234.50"`; negative for a net revenue below zero. Converted amounts are rounded to the reporting currency's minor unit (two decimal places for most currencies, none for `JPY`, `KRW`, `ISK` and `IDR`...). Amounts in an original currency are exact. |
| `currencies[].net` | string | yes | An amount of money as a decimal string, for example `"1234.50"`; negative for a net revenue below zero. Converted amounts are rounded to the reporting currency's minor unit (two decimal places for most currencies, none for `JPY`, `KRW`, `ISK` and `IDR`...). Amounts in an original currency are exact. |
| `currencies[].revenue_events` | integer (int64) | yes |  |
| `currencies[].refund_events` | integer (int64) | yes |  |
| `currencies[].unconverted_events` | integer (int64) | yes | Events of this currency left out of the converted amounts: no reference rate of the currency within 7 days before the event's date (a currency the European Central Bank does not publish, or a date before the first rate loaded). |
| `days` | array of object | yes | Each local date of the range, oldest first, in the reporting currency. |
| `days[].date` | string (date) | yes |  |
| `days[].gross` | string | yes | An amount of money as a decimal string, for example `"1234.50"`; negative for a net revenue below zero. Converted amounts are rounded to the reporting currency's minor unit (two decimal places for most currencies, none for `JPY`, `KRW`, `ISK` and `IDR`...). Amounts in an original currency are exact. |
| `days[].refunds` | string | yes | An amount of money as a decimal string, for example `"1234.50"`; negative for a net revenue below zero. Converted amounts are rounded to the reporting currency's minor unit (two decimal places for most currencies, none for `JPY`, `KRW`, `ISK` and `IDR`...). Amounts in an original currency are exact. |
| `days[].net` | string | yes | An amount of money as a decimal string, for example `"1234.50"`; negative for a net revenue below zero. Converted amounts are rounded to the reporting currency's minor unit (two decimal places for most currencies, none for `JPY`, `KRW`, `ISK` and `IDR`...). Amounts in an original currency are exact. |
| `comparison` | object | no | The comparison range's totals in the reporting currency; present only with `compare`. |
| `comparison.range` | object | yes | The range the numbers are for, as resolved by the server. |
| `comparison.range.preset` | one of `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, `custom` | yes |  |
| `comparison.range.from` | string (date) | yes | First local date. |
| `comparison.range.to` | string (date) | yes | Last local date, included. |
| `comparison.range.timezone` | string | yes | The site's timezone used to resolve the dates. |
| `comparison.range.days` | integer | yes | Number of local dates in the range. Average daily visitors divides by this. |
| `comparison.gross` | string | yes | An amount of money as a decimal string, for example `"1234.50"`; negative for a net revenue below zero. Converted amounts are rounded to the reporting currency's minor unit (two decimal places for most currencies, none for `JPY`, `KRW`, `ISK` and `IDR`...). Amounts in an original currency are exact. |
| `comparison.refunds` | string | yes | An amount of money as a decimal string, for example `"1234.50"`; negative for a net revenue below zero. Converted amounts are rounded to the reporting currency's minor unit (two decimal places for most currencies, none for `JPY`, `KRW`, `ISK` and `IDR`...). Amounts in an original currency are exact. |
| `comparison.net` | string | yes | An amount of money as a decimal string, for example `"1234.50"`; negative for a net revenue below zero. Converted amounts are rounded to the reporting currency's minor unit (two decimal places for most currencies, none for `JPY`, `KRW`, `ISK` and `IDR`...). Amounts in an original currency are exact. |
| `comparison.revenue_events` | integer (int64) | yes |  |
| `comparison.refund_events` | integer (int64) | yes |  |

Example (long lists shortened):

```json
{
  "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
  "environment": "production",
  "range": {
    "preset": "7d",
    "from": "2026-12-07",
    "to": "2026-12-13",
    "timezone": "Europe/Berlin",
    "days": 7
  },
  "reporting_currency": "EUR",
  "gross": "3692.85",
  "refunds": "120.00",
  "net": "3572.85",
  "revenue_events": 119,
  "refund_events": 3,
  "rates": {
    "source": "ecb",
    "first_date": "2026-12-07",
    "last_date": "2026-12-11"
  },
  "currencies": [
    {
      "currency": "EUR",
      "gross": "2980.50",
      "refunds": "120.00",
      "net": "2860.50",
      "revenue_events": 98,
      "refund_events": 3,
      "unconverted_events": 0
    },
    {
      "currency": "USD",
      "gross": "750.00",
      "refunds": "0.00",
      "net": "750.00",
      "revenue_events": 21,
      "refund_events": 0,
      "unconverted_events": 0
    }
  ],
  "days": [
    {
      "date": "2026-12-07",
      "gross": "512.40",
      "refunds": "0.00",
      "net": "512.40"
    },
    {
      "date": "2026-12-08",
      "gross": "498.10",
      "refunds": "40.00",
      "net": "458.10"
    },
    {
      "date": "2026-12-09",
      "gross": "530.25",
      "refunds": "0.00",
      "net": "530.25"
    }
  ]
}
```

Errors:

- **400**: `bad_request`: the request could not be parsed, for example invalid JSON or an unknown query parameter.
- **401**: `unauthenticated`: no valid access token was sent, or a tracking key was used.
- **403**: `insufficient_scope`: the secret API key does not have the `stats:read` scope.
- **404**: `not_found`: the resource does not exist, or the caller is not a member of its organization.
- **422**: `validation_failed`: a query parameter is invalid, for example `from` without `range=custom`, a date outside retention, a comparison before the retention period, or `interval=hour` on a range longer than 7 days. Or `query_too_expensive`: the query would read too much data.
- **429**: `rate_limited`: too many requests from this user or API key, or too many queries of one API key at a time. Retry after `Retry-After` seconds.
- **500**: `internal_error`: an unexpected error. The body has a `request_id` and no internal details.
- **503**: `service_unavailable`: a database or the identity provider is temporarily unavailable. Retry after `Retry-After` seconds.

### Get the numbers of a custom report {#getReportResults}

`GET /api/v1/sites/{site_id}/stats/reports/{report_id}`

Runs the saved report (see the Reports tag) as the matching Stats API operation, with the
same queries, cache and cost limits, so its numbers are the ones that operation gives for
the same parameters: `totals` fills `aggregate` like `getStatsAggregate`, `timeseries`
fills `timeseries` like `getStatsTimeseries`, and `breakdown` fills `breakdown` like the
first page of `getStatsBreakdown`. The range rule is resolved on today's date in the
site's timezone. A custom range that no longer lies in the site's retention period, or an
environment the site no longer has, answers `422 validation_failed` with a pointer under
`/definition`.

| Parameter | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `site_id` | path | string (uuid) | yes | The site's ID. |
| `report_id` | path | string (uuid) | yes | The custom report's ID. |

**200**: The report's numbers.

| Field | Type | Always | Description |
| --- | --- | --- | --- |
| `report_id` | string (uuid) | no | The saved report; absent in a preview. |
| `name` | string | no | The saved report's name; absent in a preview. |
| `definition` | object | yes | What a custom report shows. Every member is checked against an allow-list for the type: \| `type` \| `metrics` \| `dimension` \| `interval` \| `limit` \| `chart` \| \| --- \| --- \| --- \| --- \| --- \| --- \| \| `totals` \| any `AggregateMetric` \| not allowed \| not allowed \| not allowed \| `number`, `table` \| \| `timeseries` \| any `TimeseriesMetric` \| not allowed \| `day` (default) or `hour` \| not allowed \| `line`, `bar`, `table` \| \| `breakdown` \| `visitors`, `pageviews` \| required \| not allowed \| 1 to 100, default 10 \| `bar`, `table` \| `interval: hour` needs a range of at most 7 days: `today`, `yesterday`, `7d`, or a `custom` range that short. `filters` are the Stats API `filter` values, checked like them. `environment` must be one of the site's; it defaults to `production`. In responses the defaults are filled in. |
| `definition.type` | one of `totals`, `timeseries`, `breakdown` | yes | What a report shows: `totals`, metrics over the range (like `getStatsAggregate`); `timeseries`, metrics per day or hour (like `getStatsTimeseries`); or `breakdown`, the top values of a dimension (like `getStatsBreakdown`). |
| `definition.dimension` | one of `page`, `referrer`, `source`, `channel`, `medium`, `campaign`, `term`, `content`, `country`, `region`, `city`, `device`, `browser`, `os` | no | A dimension of the breakdown; the values are explained on `getStatsBreakdown`. |
| `definition.interval` | one of `day`, `hour` | no |  |
| `definition.metrics` | array of one of `pageviews`, `visitors`, `average_daily_visitors`, `custom_events`, `visits`, `bounce_rate`, `visit_duration`, `views_per_visit` | yes |  |
| `definition.filters` | array of string | no | The Stats API `filter` values, `dimension:operator:value`, all of which must match. |
| `definition.range` | object | yes | The date range rule, resolved on the day the report is run: a preset such as `30d`, or `custom` with fixed dates, which must lie in the site's retention period. |
| `definition.range.preset` | one of `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, `custom` | yes |  |
| `definition.range.from` | string (date) | no | First local date; required with `custom` and allowed only with it. |
| `definition.range.to` | string (date) | no | Last local date, not before `from`; required with `custom` and allowed only with it. |
| `definition.environment` | string | no | Name of an environment of a site. Every site has `production`; others are added per site. |
| `definition.limit` | integer | no |  |
| `definition.chart` | one of `number`, `line`, `bar`, `table` | yes | How a report is drawn: `totals` allow `number` and `table`; `timeseries` allow `line`, `bar` and `table`; `breakdown` allow `bar` and `table`. |
| `aggregate` | object | no |  |
| `aggregate.site_id` | string (uuid) | yes | A UUID, generated by the server. |
| `aggregate.environment` | string | yes | Name of an environment of a site. Every site has `production`; others are added per site. |
| `aggregate.range` | object | yes | The range the numbers are for, as resolved by the server. |
| `aggregate.range.preset` | one of `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, `custom` | yes |  |
| `aggregate.range.from` | string (date) | yes | First local date. |
| `aggregate.range.to` | string (date) | yes | Last local date, included. |
| `aggregate.range.timezone` | string | yes | The site's timezone used to resolve the dates. |
| `aggregate.range.days` | integer | yes | Number of local dates in the range. Average daily visitors divides by this. |
| `aggregate.results` | object | yes | One entry per requested metric. |
| `aggregate.results.pageviews` | object | no |  |
| `aggregate.results.pageviews.value` | integer (int64) | yes |  |
| `aggregate.results.visitors` | object | no |  |
| `aggregate.results.visitors.value` | integer (int64) | yes |  |
| `aggregate.results.average_daily_visitors` | object | no | Visitors divided by the number of local dates, rounded to one decimal place. |
| `aggregate.results.average_daily_visitors.value` | number | yes |  |
| `aggregate.results.custom_events` | object | no |  |
| `aggregate.results.custom_events.value` | integer (int64) | yes |  |
| `aggregate.results.visits` | object | no |  |
| `aggregate.results.visits.value` | integer (int64) | yes |  |
| `aggregate.results.bounce_rate` | object | no | The share of visits whose only event is one pageview, from 0 to 1, rounded to three decimal places. Null without visits. |
| `aggregate.results.bounce_rate.value` | number or null | yes |  |
| `aggregate.results.visit_duration` | object | no | The average duration of the visits with more than one event, in seconds, rounded to the second. Single-event visits are left out. Null without such visits. |
| `aggregate.results.visit_duration.value` | integer or null | yes |  |
| `aggregate.results.views_per_visit` | object | no | Pageviews in visits divided by visits, rounded to two decimal places. Null without visits. |
| `aggregate.results.views_per_visit.value` | number or null | yes |  |
| `aggregate.comparison` | object | no | The comparison range's numbers; present only with `compare`. |
| `aggregate.comparison.range` | object | yes | The range the numbers are for, as resolved by the server. |
| `aggregate.comparison.range.preset` | one of `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, `custom` | yes |  |
| `aggregate.comparison.range.from` | string (date) | yes | First local date. |
| `aggregate.comparison.range.to` | string (date) | yes | Last local date, included. |
| `aggregate.comparison.range.timezone` | string | yes | The site's timezone used to resolve the dates. |
| `aggregate.comparison.range.days` | integer | yes | Number of local dates in the range. Average daily visitors divides by this. |
| `aggregate.comparison.results` | object | yes | One entry per requested metric. |
| `aggregate.comparison.results.pageviews` | object | no |  |
| `aggregate.comparison.results.visitors` | object | no |  |
| `aggregate.comparison.results.average_daily_visitors` | object | no | Visitors divided by the number of local dates, rounded to one decimal place. |
| `aggregate.comparison.results.custom_events` | object | no |  |
| `aggregate.comparison.results.visits` | object | no |  |
| `aggregate.comparison.results.bounce_rate` | object | no | The share of visits whose only event is one pageview, from 0 to 1, rounded to three decimal places. Null without visits. |
| `aggregate.comparison.results.visit_duration` | object | no | The average duration of the visits with more than one event, in seconds, rounded to the second. Single-event visits are left out. Null without such visits. |
| `aggregate.comparison.results.views_per_visit` | object | no | Pageviews in visits divided by visits, rounded to two decimal places. Null without visits. |
| `timeseries` | object | no |  |
| `timeseries.site_id` | string (uuid) | yes | A UUID, generated by the server. |
| `timeseries.environment` | string | yes | Name of an environment of a site. Every site has `production`; others are added per site. |
| `timeseries.range` | object | yes | The range the numbers are for, as resolved by the server. |
| `timeseries.range.preset` | one of `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, `custom` | yes |  |
| `timeseries.range.from` | string (date) | yes | First local date. |
| `timeseries.range.to` | string (date) | yes | Last local date, included. |
| `timeseries.range.timezone` | string | yes | The site's timezone used to resolve the dates. |
| `timeseries.range.days` | integer | yes | Number of local dates in the range. Average daily visitors divides by this. |
| `timeseries.interval` | one of `day`, `hour` | yes |  |
| `timeseries.points` | array of object | yes |  |
| `timeseries.points[].start` | string (date-time) | yes | Start of the interval in the site's local time, with its UTC offset. |
| `timeseries.points[].pageviews` | integer (int64) | no |  |
| `timeseries.points[].visitors` | integer (int64) | no |  |
| `timeseries.points[].custom_events` | integer (int64) | no |  |
| `timeseries.points[].visits` | integer (int64) | no |  |
| `timeseries.points[].bounce_rate` | number | no | The share of the interval's visits whose only event is one pageview, from 0 to 1, rounded to three decimal places. Absent for an interval without visits. |
| `timeseries.comparison` | object | no | The comparison range's points, oldest first; present only with `compare`. |
| `timeseries.comparison.range` | object | yes | The range the numbers are for, as resolved by the server. |
| `timeseries.comparison.range.preset` | one of `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, `custom` | yes |  |
| `timeseries.comparison.range.from` | string (date) | yes | First local date. |
| `timeseries.comparison.range.to` | string (date) | yes | Last local date, included. |
| `timeseries.comparison.range.timezone` | string | yes | The site's timezone used to resolve the dates. |
| `timeseries.comparison.range.days` | integer | yes | Number of local dates in the range. Average daily visitors divides by this. |
| `timeseries.comparison.points` | array of object | yes |  |
| `timeseries.comparison.points[].start` | string (date-time) | yes | Start of the interval in the site's local time, with its UTC offset. |
| `timeseries.comparison.points[].pageviews` | integer (int64) | no |  |
| `timeseries.comparison.points[].visitors` | integer (int64) | no |  |
| `timeseries.comparison.points[].custom_events` | integer (int64) | no |  |
| `timeseries.comparison.points[].visits` | integer (int64) | no |  |
| `timeseries.comparison.points[].bounce_rate` | number | no | The share of the interval's visits whose only event is one pageview, from 0 to 1, rounded to three decimal places. Absent for an interval without visits. |
| `breakdown` | object | no |  |
| `breakdown.site_id` | string (uuid) | yes | A UUID, generated by the server. |
| `breakdown.environment` | string | yes | Name of an environment of a site. Every site has `production`; others are added per site. |
| `breakdown.range` | object | yes | The range the numbers are for, as resolved by the server. |
| `breakdown.range.preset` | one of `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, `custom` | yes |  |
| `breakdown.range.from` | string (date) | yes | First local date. |
| `breakdown.range.to` | string (date) | yes | Last local date, included. |
| `breakdown.range.timezone` | string | yes | The site's timezone used to resolve the dates. |
| `breakdown.range.days` | integer | yes | Number of local dates in the range. Average daily visitors divides by this. |
| `breakdown.dimension` | one of `page`, `referrer`, `source`, `channel`, `medium`, `campaign`, `term`, `content`, `country`, `region`, `city`, `device`, `browser`, `os` | yes | A dimension of the breakdown; the values are explained on `getStatsBreakdown`. |
| `breakdown.not_collected` | boolean | no | Present and `true` when the site no longer stores this dimension (`region` or `city`, by its location precision); the rows then hold only events stored before the change. |
| `breakdown.rows` | array of object | yes |  |
| `breakdown.rows[].value` | string or null | yes | The dimension value, or null for none or unknown (see `getStatsBreakdown`). |
| `breakdown.rows[].visitors` | integer (int64) | yes |  |
| `breakdown.rows[].pageviews` | integer (int64) | yes |  |
| `breakdown.rows[].visits` | integer (int64) | no | With `count=visits`, the visits that started with this value; absent otherwise. |
| `breakdown.next_cursor` | string or null | yes | Pass as `cursor` to get the next page; null on the last page. |

Example (long lists shortened):

```json
{
  "report_id": "0193ba60-1c2d-7e3f-8a4b-5c6d7e8f9a0b",
  "name": "Visitors by country",
  "definition": {
    "type": "breakdown",
    "dimension": "country",
    "metrics": [
      "visitors",
      "pageviews"
    ],
    "filters": [
      "page:contains:/docs"
    ],
    "range": {
      "preset": "30d"
    },
    "environment": "production",
    "limit": 10,
    "chart": "bar"
  },
  "breakdown": {
    "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
    "environment": "production",
    "range": {
      "preset": "30d",
      "from": "2026-11-28",
      "to": "2026-12-27",
      "timezone": "Europe/Berlin",
      "days": 30
    },
    "dimension": "country",
    "rows": [
      {
        "value": "DE",
        "visitors": 412,
        "pageviews": 1290
      },
      {
        "value": "US",
        "visitors": 187,
        "pageviews": 455
      },
      {
        "value": null,
        "visitors": 12,
        "pageviews": 20
      }
    ],
    "next_cursor": null
  }
}
```

Errors:

- **401**: `unauthenticated`: no valid access token was sent, or a tracking key was used.
- **403**: `insufficient_scope`: the secret API key does not have the `stats:read` scope.
- **404**: `not_found`: the resource does not exist, or the caller is not a member of its organization.
- **422**: `validation_failed`: the report definition is not allowed, for example a metric its type does not allow, or its range no longer fits the site's retention period; `errors` lists each problem with a pointer into the definition. Or `query_too_expensive`: the query would read too much data. Or `idempotency_key_reused` (`previewReport`).
- **429**: `rate_limited`: too many requests from this user or API key, or too many queries of one API key at a time. Retry after `Retry-After` seconds.
- **500**: `internal_error`: an unexpected error. The body has a `request_id` and no internal details.
- **503**: `service_unavailable`: a database or the identity provider is temporarily unavailable. Retry after `Retry-After` seconds.

### Get the visits at each step of a funnel {#getStatsFunnel}

`GET /api/v1/sites/{site_id}/stats/funnels/{funnel_id}`

For each step of the funnel (see the Funnels tag), in order:

- `visits`: the visits that started in the range and reached the step. A visit counts
  on the date it started.
- `conversion_rate`: visits ÷ the visits of the first step, from 0 to 1, rounded to
  three decimal places; null when the first step has no visits.
- `drop_off`: the visits of the step before that did not reach this one; 0 for the
  first step.
- `drop_off_rate`: drop-off ÷ the visits of the step before, rounded to three decimal
  places; null for the first step and when the step before has no visits.

With filters, every event that completes a step must also match them. Funnels read the
raw events, never rollups.

| Parameter | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `site_id` | path | string (uuid) | yes | The site's ID. |
| `funnel_id` | path | string (uuid) | yes | The funnel's ID. |
| `environment` | query | string | no | The environment to report on; `production` if omitted. An environment the site does not have returns `404`. |
| `range` | query | one of `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, `custom` | no | The range of local dates; see [Stats](#stats). With `custom`, `from` and `to` are required. Default: `30d`. |
| `from` | query | string (date) | no | First local date of a `custom` range. Not allowed with other ranges. |
| `to` | query | string (date) | no | Last local date of a `custom` range, included. Not allowed with other ranges. |
| `filter` | query | array of string | no | A filter, `dimension:operator:value`; repeat for more, all of which must match. See [Stats](#stats) for the dimensions, operators and what a filter counts. |

**200**: The visits at each step.

| Field | Type | Always | Description |
| --- | --- | --- | --- |
| `site_id` | string (uuid) | yes | A UUID, generated by the server. |
| `environment` | string | yes | Name of an environment of a site. Every site has `production`; others are added per site. |
| `range` | object | yes | The range the numbers are for, as resolved by the server. |
| `range.preset` | one of `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, `custom` | yes |  |
| `range.from` | string (date) | yes | First local date. |
| `range.to` | string (date) | yes | Last local date, included. |
| `range.timezone` | string | yes | The site's timezone used to resolve the dates. |
| `range.days` | integer | yes | Number of local dates in the range. Average daily visitors divides by this. |
| `funnel_id` | string (uuid) | yes | A UUID, generated by the server. |
| `name` | string | yes | 1 to 60 characters, not only spaces; leading and trailing spaces are removed. |
| `steps` | array of object | yes |  |
| `steps[].type` | one of `pageview`, `event` | yes | What completes the step (see the Funnels tag). |
| `steps[].path` | string or null | yes | The page of a `pageview` step; null for an `event` step. |
| `steps[].event_name` | string or null | yes | The custom event of an `event` step; null for a `pageview` step. |
| `steps[].visits` | integer (int64) | yes | Visits that reached the step. |
| `steps[].conversion_rate` | number or null | yes | Visits ÷ the visits of the first step, from 0 to 1, rounded to three decimal places; null when the first step has none. |
| `steps[].drop_off` | integer (int64) | yes | Visits of the step before that did not reach this one; 0 for the first step. |
| `steps[].drop_off_rate` | number or null | yes | Drop-off ÷ the visits of the step before, rounded to three decimal places; null for the first step and when the step before has none. |

Example (long lists shortened):

```json
{
  "site_id": "0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01",
  "environment": "production",
  "range": {
    "preset": "30d",
    "from": "2026-11-14",
    "to": "2026-12-13",
    "timezone": "Europe/Berlin",
    "days": 30
  },
  "funnel_id": "0193ba30-7a8b-7c9d-8e0f-3a4b5c6d7e8f",
  "name": "Signup funnel",
  "steps": [
    {
      "type": "pageview",
      "path": "/",
      "event_name": null,
      "visits": 24180,
      "conversion_rate": 1,
      "drop_off": 0,
      "drop_off_rate": null
    },
    {
      "type": "pageview",
      "path": "/pricing*",
      "event_name": null,
      "visits": 5320,
      "conversion_rate": 0.22,
      "drop_off": 18860,
      "drop_off_rate": 0.78
    },
    {
      "type": "event",
      "path": null,
      "event_name": "signup",
      "visits": 912,
      "conversion_rate": 0.038,
      "drop_off": 4408,
      "drop_off_rate": 0.829
    }
  ]
}
```

Errors:

- **400**: `bad_request`: the request could not be parsed, for example invalid JSON or an unknown query parameter.
- **401**: `unauthenticated`: no valid access token was sent, or a tracking key was used.
- **403**: `insufficient_scope`: the secret API key does not have the `stats:read` scope.
- **404**: `not_found`: the resource does not exist, or the caller is not a member of its organization.
- **422**: `validation_failed`: a query parameter is invalid, for example `from` without `range=custom`, a date outside retention, a comparison before the retention period, or `interval=hour` on a range longer than 7 days. Or `query_too_expensive`: the query would read too much data.
- **429**: `rate_limited`: too many requests from this user or API key, or too many queries of one API key at a time. Retry after `Retry-After` seconds.
- **500**: `internal_error`: an unexpected error. The body has a `request_id` and no internal details.
- **503**: `service_unavailable`: a database or the identity provider is temporarily unavailable. Retry after `Retry-After` seconds.

## Event schemas

These need a key with the `schemas:read` scope.

The event schemas of a site: for each event name, the properties it has, their types,
which are required and which values are allowed. Schemas are versioned: changing one adds
a new version, and every version stays readable. Ingest checks events against them in
the validation mode of each environment (`updateEnvironment`); tools such as the CLI
generate types from them.

A property is named by its flattened path, as in the tracking protocol: up to 3 segments
joined with dots, such as `plan` or `cart.total`. Its type is one of `string`,
`integer`, `decimal`, `boolean`, or an array of one of them (`string[]`, ...).
`allowed_values` limits a string, integer or decimal property, or every element of such
an array, to the values listed. A schema has at most 50 properties, as an event does, and
a site at most 500 schemas, as it has at most 500 event names. Every member can read
schemas; admins and owners create, change and delete them.

### List a site's event schemas {#listEventSchemas}

`GET /api/v1/sites/{site_id}/event-schemas`

The latest version of each schema, sorted by event name (byte order).

| Parameter | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `site_id` | path | string (uuid) | yes | The site's ID. |
| `limit` | query | integer | no | Maximum number of items on the page. Default: `50`. |
| `cursor` | query | string | no | The `next_cursor` of the previous page. Omit it for the first page. |

**200**: A page of the site's schemas.

| Field | Type | Always | Description |
| --- | --- | --- | --- |
| `data` | array of object | yes |  |
| `data[].event_name` | string | yes | An event name as the tracking protocol allows it. |
| `data[].version` | integer (int32) | yes | The version number, from 1; each change adds one. |
| `data[].description` | string or null | yes |  |
| `data[].properties` | array of object | yes | The properties, sorted by path. |
| `data[].properties[].path` | string | yes | A property's flattened path: up to 3 segments joined with dots, each starting with a letter or `_` and having up to 64 letters, digits and `_`. |
| `data[].properties[].type` | one of `string`, `integer`, `decimal`, `boolean`, `string[]`, `integer[]`, `decimal[]`, `boolean[]` | yes | The type of a property's value; `[]` marks an array of that type. |
| `data[].properties[].required` | boolean | yes | Whether every event must have the property. |
| `data[].properties[].allowed_values` | array of string or number or null | yes | The values the property may have, in the order sent; null for any value of its type. |
| `data[].properties[].description` | string or null | yes |  |
| `data[].created_at` | string (date-time) | yes | When this version was created. |
| `next_cursor` | string or null | yes | Pass as `cursor` to get the next page; null on the last page. |

Example (long lists shortened):

```json
{
  "data": [
    {
      "event_name": "checkout",
      "version": 1,
      "description": null,
      "properties": [
        {
          "path": "cart.items",
          "type": "integer",
          "required": false,
          "allowed_values": null,
          "description": null
        },
        {
          "path": "cart.total",
          "type": "decimal",
          "required": true,
          "allowed_values": null,
          "description": null
        }
      ],
      "created_at": "2026-12-25T09:05:00Z"
    },
    {
      "event_name": "signup",
      "version": 2,
      "description": "A visitor created an account.",
      "properties": [
        {
          "path": "plan",
          "type": "string",
          "required": true,
          "allowed_values": [
            "free",
            "pro",
            "team"
          ],
          "description": null
        }
      ],
      "created_at": "2026-12-26T10:00:00Z"
    }
  ],
  "next_cursor": null
}
```

Errors:

- **400**: `bad_request`: the request could not be parsed, for example invalid JSON or an unknown query parameter.
- **401**: `unauthenticated`: no valid access token was sent, or a tracking key was used.
- **403**: `insufficient_scope`: the secret API key does not have the `stats:read` scope.
- **404**: `not_found`: the resource does not exist, or the caller is not a member of its organization.
- **422**: `validation_failed`: a query parameter is invalid, for example an expired cursor or a limit above 100.
- **429**: `rate_limited`: too many requests from this user or API key, or too many queries of one API key at a time. Retry after `Retry-After` seconds.
- **500**: `internal_error`: an unexpected error. The body has a `request_id` and no internal details.
- **503**: `service_unavailable`: a database or the identity provider is temporarily unavailable. Retry after `Retry-After` seconds.

### Get the latest version of an event schema {#getEventSchema}

`GET /api/v1/sites/{site_id}/event-schemas/{event_name}`

| Parameter | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `site_id` | path | string (uuid) | yes | The site's ID. |
| `event_name` | path | string | yes | The event name the schema describes. |

**200**: The latest version of the schema.

| Field | Type | Always | Description |
| --- | --- | --- | --- |
| `event_name` | string | yes | An event name as the tracking protocol allows it. |
| `version` | integer (int32) | yes | The version number, from 1; each change adds one. |
| `description` | string or null | yes |  |
| `properties` | array of object | yes | The properties, sorted by path. |
| `properties[].path` | string | yes | A property's flattened path: up to 3 segments joined with dots, each starting with a letter or `_` and having up to 64 letters, digits and `_`. |
| `properties[].type` | one of `string`, `integer`, `decimal`, `boolean`, `string[]`, `integer[]`, `decimal[]`, `boolean[]` | yes | The type of a property's value; `[]` marks an array of that type. |
| `properties[].required` | boolean | yes | Whether every event must have the property. |
| `properties[].allowed_values` | array of string or number or null | yes | The values the property may have, in the order sent; null for any value of its type. |
| `properties[].description` | string or null | yes |  |
| `created_at` | string (date-time) | yes | When this version was created. |

Example (long lists shortened):

```json
{
  "event_name": "signup",
  "version": 2,
  "description": "A visitor created an account.",
  "properties": [
    {
      "path": "plan",
      "type": "string",
      "required": true,
      "allowed_values": [
        "free",
        "pro",
        "team"
      ],
      "description": null
    },
    {
      "path": "referral_code",
      "type": "string",
      "required": false,
      "allowed_values": null,
      "description": null
    },
    {
      "path": "seats",
      "type": "integer",
      "required": false,
      "allowed_values": null,
      "description": "Seats bought with a team plan."
    }
  ],
  "created_at": "2026-12-26T10:00:00Z"
}
```

Errors:

- **400**: `bad_request`: the request could not be parsed, for example invalid JSON or an unknown query parameter.
- **401**: `unauthenticated`: no valid access token was sent, or a tracking key was used.
- **403**: `insufficient_scope`: the secret API key does not have the `stats:read` scope.
- **404**: `not_found`: the resource does not exist, or the caller is not a member of its organization.
- **429**: `rate_limited`: too many requests from this user or API key, or too many queries of one API key at a time. Retry after `Retry-After` seconds.
- **500**: `internal_error`: an unexpected error. The body has a `request_id` and no internal details.
- **503**: `service_unavailable`: a database or the identity provider is temporarily unavailable. Retry after `Retry-After` seconds.

### List the versions of an event schema {#listEventSchemaVersions}

`GET /api/v1/sites/{site_id}/event-schemas/{event_name}/versions`

Every version of the schema, newest first.

| Parameter | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `site_id` | path | string (uuid) | yes | The site's ID. |
| `event_name` | path | string | yes | The event name the schema describes. |
| `limit` | query | integer | no | Maximum number of items on the page. Default: `50`. |
| `cursor` | query | string | no | The `next_cursor` of the previous page. Omit it for the first page. |

**200**: A page of the schema's versions.

| Field | Type | Always | Description |
| --- | --- | --- | --- |
| `data` | array of object | yes |  |
| `data[].event_name` | string | yes | An event name as the tracking protocol allows it. |
| `data[].version` | integer (int32) | yes | The version number, from 1; each change adds one. |
| `data[].description` | string or null | yes |  |
| `data[].properties` | array of object | yes | The properties, sorted by path. |
| `data[].properties[].path` | string | yes | A property's flattened path: up to 3 segments joined with dots, each starting with a letter or `_` and having up to 64 letters, digits and `_`. |
| `data[].properties[].type` | one of `string`, `integer`, `decimal`, `boolean`, `string[]`, `integer[]`, `decimal[]`, `boolean[]` | yes | The type of a property's value; `[]` marks an array of that type. |
| `data[].properties[].required` | boolean | yes | Whether every event must have the property. |
| `data[].properties[].allowed_values` | array of string or number or null | yes | The values the property may have, in the order sent; null for any value of its type. |
| `data[].properties[].description` | string or null | yes |  |
| `data[].created_at` | string (date-time) | yes | When this version was created. |
| `next_cursor` | string or null | yes | Pass as `cursor` to get the next page; null on the last page. |

Example (long lists shortened):

```json
{
  "data": [
    {
      "event_name": "signup",
      "version": 2,
      "description": "A visitor created an account.",
      "properties": [
        {
          "path": "plan",
          "type": "string",
          "required": true,
          "allowed_values": [
            "free",
            "pro",
            "team"
          ],
          "description": null
        }
      ],
      "created_at": "2026-12-26T10:00:00Z"
    },
    {
      "event_name": "signup",
      "version": 1,
      "description": "A visitor created an account.",
      "properties": [
        {
          "path": "plan",
          "type": "string",
          "required": true,
          "allowed_values": [
            "free",
            "pro",
            "team"
          ],
          "description": null
        }
      ],
      "created_at": "2026-12-25T09:00:00Z"
    }
  ],
  "next_cursor": null
}
```

Errors:

- **400**: `bad_request`: the request could not be parsed, for example invalid JSON or an unknown query parameter.
- **401**: `unauthenticated`: no valid access token was sent, or a tracking key was used.
- **403**: `insufficient_scope`: the secret API key does not have the `stats:read` scope.
- **404**: `not_found`: the resource does not exist, or the caller is not a member of its organization.
- **422**: `validation_failed`: a query parameter is invalid, for example an expired cursor or a limit above 100.
- **429**: `rate_limited`: too many requests from this user or API key, or too many queries of one API key at a time. Retry after `Retry-After` seconds.
- **500**: `internal_error`: an unexpected error. The body has a `request_id` and no internal details.
- **503**: `service_unavailable`: a database or the identity provider is temporarily unavailable. Retry after `Retry-After` seconds.

### Get a version of an event schema {#getEventSchemaVersion}

`GET /api/v1/sites/{site_id}/event-schemas/{event_name}/versions/{version}`

| Parameter | In | Type | Required | Description |
| --- | --- | --- | --- | --- |
| `site_id` | path | string (uuid) | yes | The site's ID. |
| `event_name` | path | string | yes | The event name the schema describes. |
| `version` | path | integer (int32) | yes | The version number, from 1. |

**200**: The version.

| Field | Type | Always | Description |
| --- | --- | --- | --- |
| `event_name` | string | yes | An event name as the tracking protocol allows it. |
| `version` | integer (int32) | yes | The version number, from 1; each change adds one. |
| `description` | string or null | yes |  |
| `properties` | array of object | yes | The properties, sorted by path. |
| `properties[].path` | string | yes | A property's flattened path: up to 3 segments joined with dots, each starting with a letter or `_` and having up to 64 letters, digits and `_`. |
| `properties[].type` | one of `string`, `integer`, `decimal`, `boolean`, `string[]`, `integer[]`, `decimal[]`, `boolean[]` | yes | The type of a property's value; `[]` marks an array of that type. |
| `properties[].required` | boolean | yes | Whether every event must have the property. |
| `properties[].allowed_values` | array of string or number or null | yes | The values the property may have, in the order sent; null for any value of its type. |
| `properties[].description` | string or null | yes |  |
| `created_at` | string (date-time) | yes | When this version was created. |

Example (long lists shortened):

```json
{
  "event_name": "signup",
  "version": 1,
  "description": "A visitor created an account.",
  "properties": [
    {
      "path": "plan",
      "type": "string",
      "required": true,
      "allowed_values": [
        "free",
        "pro",
        "team"
      ],
      "description": null
    },
    {
      "path": "referral_code",
      "type": "string",
      "required": false,
      "allowed_values": null,
      "description": null
    }
  ],
  "created_at": "2026-12-25T09:00:00Z"
}
```

Errors:

- **400**: `bad_request`: the request could not be parsed, for example invalid JSON or an unknown query parameter.
- **401**: `unauthenticated`: no valid access token was sent, or a tracking key was used.
- **403**: `insufficient_scope`: the secret API key does not have the `stats:read` scope.
- **404**: `not_found`: the resource does not exist, or the caller is not a member of its organization.
- **429**: `rate_limited`: too many requests from this user or API key, or too many queries of one API key at a time. Retry after `Retry-After` seconds.
- **500**: `internal_error`: an unexpected error. The body has a `request_id` and no internal details.
- **503**: `service_unavailable`: a database or the identity provider is temporarily unavailable. Retry after `Retry-After` seconds.

# Stats API

Read your numbers from your own servers, as JSON: the numbers of the dashboard and the reports, for your own reports,
spreadsheets or other tools.

## 1. Create a key

On **API & SDKs**, an owner or admin creates an [API key](api-keys.md) with **Read statistics** (`stats:read`). It
can read every website of your organization. A key with only **Send events** or only **Read event schemas** can't
read statistics.

## 2. Send a request

Send the key in the `Authorization` header. Your website's ID is the `site` value in the dashboard's address bar.

```sh
curl "https://api.staging.open-metrics.com/api/v1/sites/SITE_ID/stats/aggregate?range=30d" \
  -H "Authorization: Bearer $OPEN_METRICS_API_KEY"
```

The answer has the totals of the dashboard cards for the last 30 days:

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
    "pageviews": { "value": 128430 },
    "visitors": { "value": 48750 },
    "average_daily_visitors": { "value": 1625.0 },
    "custom_events": { "value": 9120 },
    "visits": { "value": 61240 },
    "bounce_rate": { "value": 0.412 },
    "visit_duration": { "value": 154 },
    "views_per_visit": { "value": 2.1 }
  }
}
```

## Endpoints {#endpoints}

All are `GET` requests for one website, under `/api/v1/sites/{site_id}/stats/`. The
[API reference](api-reference.md) lists every parameter and field of each one. Metric names and definitions are those
of [Metrics explained](../use/metrics.md#exact-definitions).

| Endpoint | Returns |
| --- | --- |
| `aggregate` | Totals: visitors, pageviews, visits, bounce rate and more |
| `timeseries` | Metrics per day, or per hour for ranges of up to 7 days |
| `breakdown` | Top pages, sources, countries, devices and more |
| `events` | Custom events with their counts and properties |
| `pages` | Pages with entries, exits, time on page and scroll depth |
| `conversions` | Conversions of the website's goals |
| `funnels/{funnel_id}` | A funnel's visits per step |
| `reports/{report_id}` | A saved custom report's numbers, the same as `aggregate`, `timeseries` or `breakdown` give for its settings |
| `revenue` | Revenue in the reporting currency |
| `realtime` | Visitors in the last 5 minutes |
| `live` | The last 30 minutes, minute by minute |

## Parameters

They work like the dashboard:

| Parameter | Values |
| --- | --- |
| `range` | `today`, `yesterday`, `7d`, `30d`, `90d`, `month`, `last_month`, or `custom` with `from` and `to` (dates in the website's timezone) |
| `environment` | Default `production` |
| `filter` | Up to five, such as `country:is:DE` or `page:contains:/blog` |

## Limits

- 600 requests per minute per key. Each answer has the headers `RateLimit-Limit`, `RateLimit-Remaining` and
  `RateLimit-Reset` (seconds until the minute ends).
- At most 4 requests of one key at the same time: wait for an answer before you send more.
- Answers are cached for 10 seconds, so asking more often returns the same numbers.
- Each query may run for 5 seconds and read a limited amount of data. A query over the limit is refused: ask for a
  shorter range or fewer filters.

## Errors

Errors are JSON problem details (`application/problem+json`) with a `code` and a `request_id` (quote it when you
contact support):

| Status | Meaning |
| --- | --- |
| `401 unauthenticated` | The key is unknown or revoked, or is a previous secret whose grace period ended, or it was sent to an endpoint outside the Stats API. |
| `403 insufficient_scope` | The key doesn't have **Read statistics**. |
| `404 not_found` | The website, environment, funnel or report doesn't exist, or belongs to another organization. |
| `422` | A parameter is invalid (`validation_failed`, naming the parameter), or the query would read too much data (`query_too_expensive`). |
| `429 rate_limited` | Too many requests, or too many at the same time. Wait for the seconds in `Retry-After`. |
| `503 service_unavailable` | Try again after the seconds in `Retry-After`. |

Each code is explained under [Error codes](../problems.md). Every parameter and field is in the
[API reference](api-reference.md), generated from the repository's
[OpenAPI contract](https://github.com/Ndacyayisenga-droid/OpenMetrics/blob/main/contracts/openapi.yaml).

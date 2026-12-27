# Stats API

Read your numbers from your own servers, as JSON: for your own reports, spreadsheets or other tools.

## 1. Create a key

On **API & SDKs**, create an [API key](api-keys.md) with **Read statistics** (`stats:read`). It can read every
website of your organization.

## 2. Send a request

Send the key in the `Authorization` header. Your website's ID is the `site` value in the dashboard's address bar.

```sh
curl "https://api.staging.open-metrics.com/api/v1/sites/SITE_ID/stats/aggregate?range=30d" \
  -H "Authorization: Bearer $OPEN_METRICS_API_KEY"
```

The answer has the totals of the dashboard cards for the last 30 days.

## Endpoints

All are `GET` requests for one website, under `/api/v1/sites/{site_id}/stats/`. The
[API reference](api-reference.md) lists every parameter and field of each one.

| Endpoint | Returns |
| --- | --- |
| `aggregate` | Totals: visitors, pageviews, visits, bounce rate and more |
| `timeseries` | Metrics per hour, day, week or month |
| `breakdown` | Top pages, sources, countries, devices and more |
| `events` | Custom events with their counts and properties |
| `pages` | Pages with entries, exits and time on page |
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

- 600 requests per minute per key, and at most 4 at the same time. Each answer has `RateLimit-*` headers.
- Answers are cached for 10 seconds.
- A query that would read too much data is refused: ask for a shorter range or fewer filters.

## Errors

Errors are JSON with a `code` and a `request_id` (quote it when you contact support):

| Status | Meaning |
| --- | --- |
| `401 unauthenticated` | The key is unknown or revoked. |
| `403 insufficient_scope` | The key doesn't have **Read statistics**. |
| `404 not_found` | The website, funnel or report doesn't exist, or belongs to another organization. |
| `422` | A parameter is invalid, or the query is too large. |
| `429 rate_limited` | Too many requests. Wait for the seconds in `Retry-After`. |
| `503 service_unavailable` | Try again after the seconds in `Retry-After`. |

Each code is explained under [Error codes](../problems.md). Every parameter and field is in the
[API reference](api-reference.md), generated from the repository's
[OpenAPI contract](https://github.com/Ndacyayisenga-droid/OpenMetrics/blob/main/contracts/openapi.yaml).

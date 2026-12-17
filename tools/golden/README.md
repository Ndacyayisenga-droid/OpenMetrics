# Golden datasets

Small datasets with expected results counted by hand. Every metric shown to customers has a golden-dataset test against them (docs/ARCHITECTURE.md sections 6.4 and 16, docs/metrics.md).

| File | Test | Covers |
| --- | --- | --- |
| [phase1.json](phase1.json) | `services/backend/.../stats/GoldenDatasetIntegrationTests` | Every Phase 1 metric: pageviews, visitors, average daily visitors, custom events, daily unique visitors, visitors now, the breakdowns (page, referrer, source, country, device, browser, OS) and custom events by name |

## How the Phase 1 test uses the dataset

1. It creates two sites, `berlin` (Europe/Berlin) and `new_york` (America/New_York), each with its own hostname and tracking key.
2. It sends every request of `requests` to both sites through `POST /t/v1/events`, as the browser script does. Before each request it sets the application's clock to the request's day and time (UTC), so ingest stamps the events with that time. Each `visitor` has its own IP address, sent in `X-Forwarded-For`, and user agent. The IP addresses are in MaxMind's test database, so they resolve to GB, SE and US.
3. It sets the clock to `now` and builds the daily rollup. Days 1 to 3 are closed, so they are built; day 4 is not.
4. It reads every metric for days 1 to 4 twice: from the raw events only, and from the rollup for days 1 to 3 and the raw events for day 4. Both must equal `expected`.

The days are numbered 1 to 4, and the test puts day 4 ten days back. Fixed dates would fall out of the 24-month retention one day. The times avoid 21:00–24:00 and 04:00–06:00 UTC, so every event has the same local date in winter and in summer time. Daylight-saving and midnight cases come in Phase 2.

## What the dataset contains

| Visitor | Country | Browser, OS, device |
| --- | --- | --- |
| A | GB | Chrome, Windows, desktop |
| B | SE | Safari, iOS, mobile |
| C | US | Firefox, macOS, desktop |
| bot | GB | Googlebot: stored, never counted |

The cases that matter:

- **Duplicates:**
  - `e4` is retried 5 minutes later. Ingest drops the retry: it is within the 15-minute retry window.
  - `e9` is sent twice in one request, then again 30 minutes later. Ingest stores it twice, and every metric counts it once.
- **Two timezones:**
  - The pageviews at day 1 23:30 and day 2 02:00 are on day 2 in Berlin, but on day 1 in New York.
  - So in New York, visitor A has three pageviews on day 1 and is one daily visitor. In Berlin, A is a visitor on day 1 and on day 2.
- **Referrers:**
  - An internal referrer (`e2`, from `/`) counts as no referrer.
  - The UTM source `newsletter` counts as a source, but not as a referrer.
- **Visitors now:**
  - Visitors now counts the visitors with an event in the 5 minutes up to `now`, but not exactly 5 minutes before.
  - A's pageview at 17:55:00 is therefore left out. C at 17:56 and B at 17:57 count, so visitors now is 2.

## Counting the expected values

A row of a table below is one local date. Visitors are counted once per date (docs/metrics.md), so a visitor is a (date, visitor) pair. A bot is never counted. Event IDs are those of `phase1.json`.

**Berlin**

| Day | Pageviews | Custom events | Daily visitors |
| --- | --- | --- | --- |
| 1 | e1, e2 (A), e4 (B) = 3 | e3 = 1 | A, B = 2 |
| 2 | e6 (C), e7 (A), e8 (B) = 3 | e9 = 1 | C, A, B = 3 |
| 3 | e10, e12 (C) = 2 | e11 = 1 | C = 1 |
| 4 | e13 (A), e17 (A), e16 (B) = 3 | e14, e15 = 2 | A, C, B = 3 |
| Total | 11 | 5 | 9; average 9 ÷ 4 = 2.25, shown as 2.3 |

**New York**

| Day | Pageviews | Custom events | Daily visitors |
| --- | --- | --- | --- |
| 1 | e1, e2, e7 (A), e4 (B), e6 (C) = 5 | e3 = 1 | A, B, C = 3 |
| 2 | e8 (B) = 1 | e9 = 1 | B = 1 |
| 3 | e10, e12 (C) = 2 | e11 = 1 | C = 1 |
| 4 | e13, e17 (A), e16 (B) = 3 | e14, e15 = 2 | A, C, B = 3 |
| Total | 11 | 5 | 8; average 8 ÷ 4 = 2.0 |

**Breakdowns.** These count pageviews only; visitors are (date, visitor) pairs among those pageviews.

- **Page `/`:**
  - Berlin: e1, e4, e6, e7, e10, e13 and e16 are 7 pageviews and 7 pairs.
  - New York: the same 7 pageviews, but e1 and e7 are both (day 1, A), so there are 6 pairs.
- **Page `/pricing`:** e2, e8, e12 and e17 are 4 pageviews and 4 pairs in both sites.
- **Rows that are equal on visitors** are ordered by pageviews, then by value. For example, Berlin's GB row (3 visitors, 5 pageviews) comes before its SE row (3 visitors, 3 pageviews).

**Custom events by name:**

- `click` (e9 by B, e14 by A, e15 by C) has 3 events and 3 visitors.
- `signup` (e3 by A, e11 by C) has 2 events and 2 visitors.

## Changing the dataset

- **Expected values:** count them by hand and update the tables above. Never copy them from a test run.
- **Metric definitions:** if you change one, change the dataset, docs/metrics.md and ARCHITECTURE.md section 6.4 in the same pull request.

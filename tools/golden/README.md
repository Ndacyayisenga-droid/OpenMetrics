# Golden datasets

Small datasets with expected results counted by hand. Every metric shown to customers has a golden-dataset test against them (docs/ARCHITECTURE.md sections 6.4 and 16, docs/metrics.md).

| File | Test | Covers |
| --- | --- | --- |
| [phase1.json](phase1.json) | `services/backend/.../stats/GoldenDatasetIntegrationTests` | Every Phase 1 metric: pageviews, visitors, average daily visitors, custom events, daily unique visitors, visitors now, the breakdowns (page, referrer, source, channel, UTM medium, campaign, term and content, country, region, city, device, browser, OS) and custom events by name; also filters, comparisons, the conversions of goals and the visits at each step of funnels |
| [sessions.json](sessions.json) | `services/backend/.../stats/SessionGoldenDatasetIntegrationTests` | The session metrics: visits, bounce rate, visit duration, views per visit, and the entry and exit page of every visit; around midnight, on the 23- and 25-hour days of daylight-saving time, across a timezone change, and for single-event visits |
| [revenue.json](revenue.json) | `services/backend/.../stats/RevenueGoldenDatasetIntegrationTests` | Revenue: gross, refunds and net in euros, US dollars and yen, with a filter; totals per original currency; the reference rates of days without rates and of a weekend; a currency without rates; a retry, a bot and a negative amount |

## How the Phase 1 test uses the dataset

1. It creates two sites, `berlin` (Europe/Berlin) and `new_york` (America/New_York), each with its own hostname and tracking key.
2. It sends every request of `requests` to both sites through `POST /t/v1/events`, as the browser script does. Before each request it sets the application's clock to the request's day and time (UTC), so ingest stamps the events with that time. Each `visitor` has its own IP address, sent in `X-Forwarded-For`, and user agent. The IP addresses are in MaxMind's test database, so they resolve to GB, SE and US.
3. It sets the clock to `now` and builds the daily rollup. Days 1 to 3 are closed, so they are built; day 4 is not.
4. It reads every metric for days 1 to 4 twice: from the raw events only, and from the rollup for days 1 to 3 and the raw events for day 4. Both must equal `expected`.

The days are numbered 1 to 4, and the test puts day 4 ten days back. Fixed dates would fall out of the 24-month retention one day. The times avoid 21:00–24:00 and 04:00–06:00 UTC, so every event has the same local date in winter and in summer time. The daylight-saving and midnight cases are in `sessions.json`.

## What the dataset contains

| Visitor | Country, region, city | Browser, OS, device |
| --- | --- | --- |
| A | GB, England, London | Chrome, Windows, desktop |
| B | SE, Östergötland County, Linköping | Safari, iOS, mobile |
| C | US, Washington, Milton | Firefox, macOS, desktop |
| bot | GB, England, London | Googlebot: stored, never counted |

The locations come from the city test database that `TestCityDatabase` writes (`services/backend/src/test/resources/geoip`). Each visitor has one region and one city, so the region and city rows count like the country rows.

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
  - `e4` also has a UTM medium, campaign, term and content, each with its own value, so every UTM breakdown has one row with a value besides its "none" row.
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

**Comparisons** (`comparisons`) are read from the tables above. Because visitors are counted once per date, the visitors of several dates are the sum of their daily visitors:

- Days 3 and 4 compared with the previous period, days 1 and 2. Berlin: 4 visitors (average 2.0), 5 pageviews, 3 custom events, against 5 visitors (2.5), 6 pageviews, 2 custom events. New York: the same range against 4 visitors (2.0), 6 pageviews, 2 custom events.
- Day 4 compared with the custom range of days 1 to 3. Berlin: 6 visitors (6 ÷ 3 = 2.0), 8 pageviews, 3 custom events. New York: 5 visitors (5 ÷ 3 = 1.67, shown as 1.7), 8 pageviews, 3 custom events.

**Conversions** (`conversions`) count the visits (30 minutes without an event end a visit; a visit belongs to the date it started) or the visitors of each of `goals` over days 1 to 4. Each site has 10 visits:

| Visitor | Berlin | New York |
| --- | --- | --- |
| A | day 1 (e1, e2, e3); day 2 (e7); day 4 (e13, e14); day 4 (e17) | day 1 (e1, e2, e3); day 1 (e7, at 21:00 or 22:00); day 4 (e13, e14); day 4 (e17) |
| B | day 1 (e4); day 2 (e8, e9); day 4 (e16) | the same |
| C | day 2 (e6); day 3 (e10, e11, e12); day 4 (e15) | day 1 (e6); day 3 (e10, e11, e12); day 4 (e15) |

- Pricing (`/pri*`, per visit): the visits with a /pricing pageview, e2, e8, e12 and e17: 4 of 10 (0.4) on both sites.
- Signup (per visitor): A on day 1 and C on day 3: 2 of 9 visitors in Berlin (0.222), 2 of 8 in New York (0.25).
- Click (per visit): the visits with e9, e14 and e15: 3 of 10 (0.3).
- With `country:is:GB`, only A's events match (A's IP address is in GB), and the event that completes the goal must match too: Pricing 2 of A's 4 visits (0.5); Signup 1 of A's visitors (3 in Berlin, 0.333; 2 in New York, 0.5); Click 1 of 4 (0.25).

The comparison's points are the days of the tables above, in order.

**Funnels** (`funnels`) count, per step, the visits of the table above that reached it: a visit reaches a step when one of its events matches the step after the events that reached the earlier steps.

- Signup (`/`, `/pri*`, event `signup`): the 7 visits with a pageview of `/`; of them, A's day-1 visit (e1, then e2) and C's day-3 visit (e10, then e12) view /pricing afterwards (2); only A's continues with the signup (e3): 7, 2, 1.
- Pages to pricing (`/*`, `/pricing`): the 9 visits with a pageview (C's day-4 visit has only a click); B's day-2 visit and A's last visit start on /pricing, so no later pageview of /pricing follows: 9, 2.
- With `country:is:GB`, only A's 4 visits count: Signup 3, 1, 1 (e1, e7 and e13 view `/`); Pages to pricing 4, 1.
- The steps never depend on the order of events with the same timestamp (e8 and e9, e10 and e11), whose event IDs are random.

**Breakdowns.** These count pageviews only; visitors are (date, visitor) pairs among those pageviews.

- **Page `/`:**
  - Berlin: e1, e4, e6, e7, e10, e13 and e16 are 7 pageviews and 7 pairs.
  - New York: the same 7 pageviews, but e1 and e7 are both (day 1, A), so there are 6 pairs.
- **Page `/pricing`:** e2, e8, e12 and e17 are 4 pageviews and 4 pairs in both sites.
- **Channel:** e1 has a search engine as referrer (organic search), e4's `utm_source=newsletter` is an email source (email), and e6 has an external referrer (referral). Each is 1 pageview and 1 pair. Every other pageview is direct, e2's internal referrer included:
  - Berlin: 8 pageviews in 6 pairs: (1, A), (2, A), (2, B), (3, C), (4, A), (4, B).
  - New York: 8 pageviews in 5 pairs, because e2 and e7 are both (day 1, A).
- **UTM medium, campaign, term and content:** only e4, (day 1, B), has them, so each has a row of 1 pageview and 1 pair. B has no other pageview on day 1, so the "none" row is the rest: Berlin 10 pageviews in 7 pairs, New York 10 pageviews in 6 pairs.
- **Rows that are equal on visitors** are ordered by pageviews, then by value. For example, Berlin's GB row (3 visitors, 5 pageviews) comes before its SE row (3 visitors, 3 pageviews).

**Custom events by name:**

- `click` (e9 by B, e14 by A, e15 by C) has 3 events and 3 visitors.
- `signup` (e3 by A, e11 by C) has 2 events and 2 visitors.

## The session dataset

`sessions.json` has four cases. The test creates a site for each, sends its requests through `POST /t/v1/events` with the application's clock set to each request's time, and builds the sessions rollup for the case's days. It then reads every expected range twice: from the raw events only, and from the table `sessions`. Both must equal `expected`.

**Days.** Day 0 of a case is chosen when the test runs, so it stays within the 24-month retention:

- `regular`: the latest day at least ten days back where that day, the day before and the two days after are 24 hours long in every timezone the case uses.
- `23h` and `25h`: the latest day at least ten days back with that many hours in the site's timezone. In Europe/Berlin these are the last Sundays of March and October.

**Times.** A time without an offset is the local time in the site's timezone at that moment; the test refuses one that does not exist or exists twice that day. A time with an offset (`+02:00`, `Z`) is that exact moment on the day, which the 25-hour day needs for its repeated hour.

**Definitions** (ARCHITECTURE.md sections 6.3 and 6.4). A visit belongs to the local date of its first event. A bounce is a visit whose only event is one pageview. The visit duration is averaged over visits with more than one event. A retried event counts once, at the time it was first received.

**Midnight** (Europe/Berlin, `regular`):

| Visit | Events | Pageviews | Duration | Entry → exit | Bounce |
| --- | --- | --- | --- | --- | --- |
| A, day 0, 10:00–10:20 | m1, m2, m3, m4 = 4 (m4's retry at 10:40 counts once and does not extend the visit) | 3 | 20 min | / → /docs | no |
| B, day 0, 11:00 | m5 = 1 | 1 | – | /blog → /blog | yes |
| C, day 0, 12:00:00–12:00:30 | m6, m7 = 2 | 1 | 30 s | / → / | no: m7 is an engagement event |
| D, day 0, 13:00 | m8 = 1 | 0 | – | none | no: no pageview |
| B, day 0, 15:00 | m9 = 1 | 1 | – | /pricing → /pricing | yes |
| E, day 0, 23:40 | m10 = 1 | 1 | – | / → / | yes |
| F, day 0, 23:50 – day 1, 00:35 | m11, m12, m14 = 3: carried over at 00:10, and the visit goes on at 00:35, after the carry-over window | 3 | 45 min | / → /docs | no |
| E, day 1, 00:20 | m13 = 1: 40 minutes after E's last event, so not carried over | 1 | – | /about → /about | yes |
| A, day 1, 09:00–09:10 | m15, m16 = 2 | 2 | 10 min | / → /pricing | no |

- Day 0: 7 visits, 3 bounces (0.429), 10 pageviews (1.43 per visit), duration (20 min + 30 s + 45 min) ÷ 3 = 21 min 50 s.
- Day 1: 2 visits, 1 bounce (0.500), 3 pageviews (1.50), duration 10 min.
- Days 0 and 1: 9 visits, 4 bounces (0.444), 13 pageviews (1.44), duration 75 min 30 s ÷ 4 = 1,132.5 s, rounded to 1,133 s.

**Pages of the midnight visits** (`pages`, ARCHITECTURE.md section 6.4): each pageview with the time to the next pageview of its visit. The last pageview of a visit has none.

| Visit | Pageviews, with the time to the next |
| --- | --- |
| A, day 0 | / 5 min, /pricing 15 min (m3 is not a pageview), /docs |
| B, day 0, 11:00 | /blog (a bounce) |
| C, day 0 | / (m7 is not a pageview; not a bounce) |
| B, day 0, 15:00 | /pricing (a bounce) |
| E, day 0 | / (a bounce) |
| F, day 0 | / 20 min, /pricing 25 min, /docs (on day 1, but in the visit of day 0) |
| E, day 1 | /about (a bounce) |
| A, day 1 | / 10 min, /pricing |

- Day 0: / has 4 entries (A, C, E, F), 1 bounce (0.250), 2 exits (C, E), 4 pageviews, and time on page (5 + 20 min) ÷ 2 = 750 s. /pricing has 1 entry (B), which bounced, 1 exit, 3 pageviews, and (15 + 25 min) ÷ 2 = 1,200 s. /blog has 1 entry, 1 bounce, 1 exit and no time. /docs has 2 exits (A, F), no entries (bounce rate null) and no time.
- Day 1: / has 1 entry, no bounce (0.000), 600 s. /about has 1 entry, 1 bounce, 1 exit. /pricing has 1 exit.
- Days 0 and 1: the two days added up. / has (5 + 20 + 10 min) ÷ 3 = 700 s.
- The test also sorts these rows by exits and by pageviews, as the contract says, and reads the second page of two rows.

**Spring forward** (Europe/Berlin, `23h`; 02:00 becomes 03:00): B at 01:50 and 03:10 is one visit of 20 minutes, although the wall clock moved 80 minutes. A at 00:30 and at 23:30 (in the day's last hour) gives two single-pageview visits. So: 3 visits, 2 bounces (0.667), 4 pageviews (1.33), duration 20 min.

**Fall back** (Europe/Berlin, `25h`; 03:00 becomes 02:00 again):

- A at 02:50+02:00 and 02:10+01:00 is one visit of 20 minutes, although the wall clock went back.
- B at 02:15+02:00 and 02:15+01:00 shows the same wall-clock time an hour apart, so these are two visits.
- C at 23:30 is in the day's 25th hour.
- So: 4 visits, 3 bounces (0.750), 5 pageviews (1.25), duration 20 min.

**Timezone change** (Europe/Berlin, then America/New_York from day 0 at 10:10 UTC, `regular`):

- A at 10:00 UTC (11:00 in Berlin) and 10:20 UTC (06:20 in New York) has the same local date before and after the change, so it has the same daily salt, visitor and visit: 20 minutes.
- B at 23:30 UTC is 18:30 on day 0 in New York; in Berlin it would have been day 1.
- Day 0: 2 visits, 1 bounce (0.500), 3 pageviews (1.50), duration 20 min.
- Day 1: no visits, so the rates and the duration have no value.

## Changing the dataset

- **Expected values:** count them by hand and update the tables above. Never copy them from a test run.
- **Metric definitions:** if you change one, change the dataset, docs/metrics.md and ARCHITECTURE.md section 6.4 in the same pull request.

## The revenue dataset

`revenue.json` has one site (Europe/Berlin), the rates of days 1, 2 and 5 (day 1 is a Monday, so day 6 is a Saturday; days 3 and 4 have no rates, like holidays) and 13 events. The test sets the site's reporting currency through the Sites API, inserts the rates into `fx_rates` and reads `stats/revenue` for days 1 to 6. Rates are units per euro, so an amount converts as `amount × rate(reporting) ÷ rate(original)`.

| Event | Day | Revenue | In EUR | Why |
| --- | --- | --- | --- | --- |
| e1 | 1 | purchase 100.00 EUR | 100.00 | |
| e2 | 1 | purchase 50.00 USD | 40.00 | 50 ÷ 1.25 |
| e11 | 1 | pageview | | no revenue |
| e3 | 2 | purchase 24.00 GBP | 30.00 | 24 ÷ 0.8 |
| e4 | 2 | refund 20.00 EUR | refund 20.00 | a refund event |
| e12 | 2 | purchase 10.00 USD | 8.333… | 10 ÷ 1.2 |
| e5 | 3 | purchase 60.00 USD | 50.00 | day 2's rate: 60 ÷ 1.2 |
| e13 | 3 | purchase −6.00 EUR | refund 6.00 | a negative amount |
| e6 | 4 | purchase 10.00 ARS | left out | the ECB has no ARS rate |
| e8 | 5 | refund 5.00 USD | refund 4.00 | 5 ÷ 1.25 |
| e9 | 5 | purchase 30.00 EUR, sent twice | 30.00 | counted once |
| e10 | 5 | purchase 999.00 EUR | | a bot |
| e7 | 6 | purchase 12.50 USD | 10.00 | Friday's rate: 12.5 ÷ 1.25 |

- **EUR:** gross 100 + 40 + 30 + 8.333… + 50 + 30 + 10 = 268.33; refunds 20 + 6 + 4 = 30.00; net 238.33. Day 2 is 38.33 gross (30 + 8.333…, rounded per day). 8 revenue events (with the ARS one) and 3 refunds; rates from day 1 to day 5.
- **EUR with `country:is:US`:** e2, e12, e5, e8 and e7: gross 108.33, refunds 4.00, net 104.33; day 5 has only the refund, so its net is −4.00.
- **USD:** EUR amounts × the day's USD rate, GBP × 1.2 ÷ 0.8, USD unchanged: gross 125 + 50 + 36 + 10 + 60 + 37.50 + 12.50 = 331.00; refunds 24 + 7.20 + 5 = 36.20; net 294.80.
- **JPY:** no minor unit: gross 20,000 + 8,000 + 5,400 + 1,500 + 9,000 + 6,000 + 2,000 = 51,900; refunds 3,600 + 1,080 + 800 = 5,480; net 46,420.
- The totals per original currency are exact and the same in every report: ARS 10.00 (1 left out), EUR 130.00 − 26.00, GBP 24.00, USD 132.50 − 5.00.

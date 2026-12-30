# Metric glossary

This page defines every metric Open Metrics shows. The product shows the same definitions, ground rules and limitations on its Metric glossary page (`/glossary`), and the documentation site publishes them (`docs-site/content/use/metrics.md`), and every metric's info button links to its entry there. Those texts live in the web app's message catalogue (`glossary.*` in `apps/web/src/lib/messages.ts`); `apps/web/src/lib/glossary.test.ts` fails when they no longer say what this page says, so change both together. The source of truth is [ARCHITECTURE.md section 6.4](ARCHITECTURE.md#64-metric-definitions). If the two ever disagree, that section wins and this page must be fixed.

## Ground rules

These rules apply to every metric below:

- **One site and one environment.** Numbers are never combined across sites or environments.
- **The selected date range, in local dates.** A "day" is a calendar date in the site's timezone, taken when the event is received. "Last 30 days" means 30 local dates.
- **Bots are excluded.** Events marked as bots are not counted.
- **Duplicates are counted once.** Each event has an `event_id`. If an event is sent again (for example after a retry), it still counts once.

## Visitor identification

Open Metrics does not use cookies or any other stored identifier. A visitor is recognised by a hash of the IP address and the browser's user agent, with a secret salt that changes every day:

```text
visitor_id = HMAC-SHA256(salt[site, local date], IP address ‖ user agent), truncated to 64 bits
```

The IP address and user agent are only used in memory to compute the hash. They are never stored. Each salt is deleted within about an hour after its day ends, so the same person cannot be followed from one day to the next. The one exception is a visit that goes on across midnight: a visitor active in the last 30 minutes of a day who comes back within 30 minutes keeps the previous day's hash until the visit ends, so that the visit does not split at midnight. Sections 6.1 and 6.3 of ARCHITECTURE.md have the details.

## Definitions

| Metric | Definition | Shown on |
| --- | --- | --- |
| **Pageviews** | Number of distinct events named `pageview`. | Dashboard card, traffic chart, Reports → Overview, Live page |
| **Daily unique visitors** | For one local date: number of distinct visitors (`visitor_id`s). | Basis of Visitors and Average daily visitors |
| **Visitors** | Sum of daily unique visitors over the local dates in the range. A person who visits on three different days counts three times. | Dashboard card, traffic chart, Reports → Overview, Live page |
| **Average daily visitors** | Visitors ÷ number of local dates in the range. | Dashboard card |
| **Custom events** | Number of distinct events with any name other than `pageview`, such as `signup` or `button_click`. | Dashboard card (until the website has goals), Events page |
| **Visits** | Number of visits that started in the range. A visit is one visitor's sequence of events with no gap over 30 minutes. It belongs to the local date on which it started, also when it goes on past midnight. | Dashboard card, Reports → Overview |
| **Bounce rate** | Share of visits whose only event is one pageview. A visit with any other event, such as a custom event, is not a bounce, and neither is a visit without a pageview. | Dashboard card, Reports → Overview, Reports → Engagement |
| **Visit duration** | Average time from the first to the last event of a visit, over the visits with more than one event. A visit with a single event has no duration and is left out. | Dashboard card, Reports → Engagement |
| **Views per visit** | Pageviews in visits ÷ visits. | Dashboard card, Reports → Engagement |
| **Visitors now** | Distinct visitors with at least one event in the last 5 minutes. | Live indicator in the dashboard header, Live page |
| **Live activity** | Pageviews and Visitors, as defined above, for each minute of the last 30 minutes, the running minute included, and the pages and sources with the most visitors over those 30 minutes. Pages and sources count pageviews only; a source is as in the acquisition breakdowns, and pageviews without one are direct. The numbers are read again every 5 seconds while the page is open. | Live page |
| **Custom events by name** | Custom events and Visitors, as defined above, grouped by event name, for every name other than `pageview`. Each row counts on its own: a visitor who sent two event names on one day appears in both rows. | Events page |
| **Top pages, referrers, countries, devices, browsers, operating systems** | Pageviews and Visitors, as defined above, grouped by that dimension and sorted by count. Each row counts on its own: a visitor who used two browsers on one day appears in both browser rows. | Dashboard breakdown cards |
| **Channel** | How a pageview arrived, classified from its URL's UTM parameters and its referrer when the event is received. The first rule that applies wins: paid if `utm_medium` names paid traffic (cpc, ppc, cpm, cpv, cpa, display, banner, or a medium starting with paid); email if `utm_medium` or `utm_source` is an email medium, or the referrer is a webmail or mail app; social if `utm_medium` names social media, or the referrer or `utm_source` is a known social network; organic search if `utm_medium` is organic, or the referrer is a known search engine; referral for any other external referrer or `utm_source`; direct when there is no referrer, or the referrer is one of the site's own hostnames. | Reports → Overview, Reports → Acquisition |
| **Acquisition breakdowns** | Pageviews and Visitors, as defined above, grouped by channel, source, UTM medium, UTM campaign, UTM term or UTM content and sorted by count. Source is `utm_source` if the URL had one, otherwise the referrer's hostname. Each pageview counts under its own channel and parameters: a visitor who arrives from a search engine and then opens two more pages appears under Organic search with one pageview and under Direct with two. With Count set to Visits, each visit counts once, under the channel and parameters of its first event, with its visitors and all its pageviews, so the rows add up to the visits. | Reports → Acquisition |
| **Entry pages** | Number of visits whose first pageview was this page, among the visits that started in the range. A visit without a pageview has no entry page. The bounce rate of an entry page is the share of those visits that bounced. | Reports → Engagement |
| **Exit pages** | Number of visits whose last pageview was this page, among the visits that started in the range, also when the visit went on past the end of the range. | Reports → Engagement |
| **Time on page** | Average time from a pageview to the next pageview of the same visit, over the pageviews of this page that have one, rounded to the second. The last pageview of a visit has no time on page and is left out, so a page that visits usually end on can show no time. | Reports → Engagement |
| **Scroll depth** | Average of the deepest scroll depth that the visits which viewed this page reached on it, in percent: 25, 50, 75 or 100 for the deepest quarter of the page seen, from the tracker's `scroll_depth` events (`data-scroll`). A visit with several pageviews of the page counts once, at its deepest. A visit without a `scroll_depth` event on the page counts as 0, as it scrolled less than a quarter. Without any `scroll_depth` event on the page, for example when the site does not track scroll depth, there is no value. | Reports → Engagement |
| **Countries, regions and cities** | Pageviews and Visitors, as defined above, grouped by where the visitor's IP address is, as looked up in a GeoIP database when the event is received, and sorted by count. A region is named with its country, and a city with its region and country, so that places of the same name stay apart. The location is approximate: the country is usually right, but the region and city are often where the visitor's network provider is, not the visitor. Regions and cities are known only when the server has a city-level database. Without a country, region and city are unknown too. | Dashboard countries card, Reports → Locations |
| **Filters** | Narrow every number on a page to the events that match: each filter compares one dimension (page, referrer, source, channel, a UTM parameter, country, region, city, device, browser or operating system) with a value, using is, is not, contains or does not contain; contains ignores case. With several filters an event must match all of them. Pageviews, Visitors, Custom events and the breakdowns count the matching events, so the pageviews with a filter on a breakdown row equal that row's pageviews; Visitors also counts the visitors whose matching events are custom events. Visits, Bounce rate, Visit duration, Views per visit and the entry and exit pages count the visits with at least one matching event, with all their events. Visitors now in the dashboard header is not filtered; on the Live page every number counts the matching events. A saved segment keeps a combination of filters under a name for the whole team; applying it replaces the page's filters. | Filter bar on the Dashboard, Live, Events, Reports, Goals and Funnels |
| **Comparison** | The change next to a number compares it with the same number for another period: by default the period of the same length just before the range, or the same dates a year earlier (29 February compared with 28 February), or a custom period. The change is the difference as a percentage of the earlier number; it is left out when the earlier number is 0 and the current one is not. For bounce rate, itself a percentage, the change is the difference in percentage points: 40 % to 42 % is +2.0 pp. The comparison is filtered like the range, and one that starts before the retention limit is cut at it. On the traffic chart a dashed line shows the visitors of the comparison point by point: the first day or hour of the range against the first of the comparison. | Comparison picker; changes on the Dashboard, Events, Goals, Reports → Overview, Reports → Engagement and Reports → Conversions; dashed line on the traffic chart and the Events chart |
| **Conversions** | Visits, or visitors (chosen per goal), with at least one event that completes a goal: a pageview of a page that matches the goal's path, where * matches any characters, or a custom event of the goal's name (for a revenue goal, one that carries revenue). A visit counts on the date it started; visitors are counted per day, as above. With filters, the event that completes the goal must also match them. The Dashboard card adds up the conversions of all goals. | Dashboard card (once the website has goals), Goals page, Reports → Conversions |
| **Conversion rate** | Conversions ÷ all visits (or visitors, as the goal counts) in the range, rounded to three decimal places, for example 0.132 (13.2 %). With filters, both numbers count only what matches them. None without visits. | Goals page, Reports → Conversions |
| **Funnel steps** | Visits that started in the range and completed a funnel's steps in order up to a step. A step is completed by a pageview of a page that matches its path, where * matches any characters, or by a custom event of its name; each step needs a later event of the visit than the step before, and other events may come in between. Each step also shows its share of the first step's visits and its drop-off: the visits of the step before that did not reach it. A visit counts on the date it started. With filters, every event that completes a step must also match them. | Funnels page |
| **Revenue** | The amounts sent with events, in their original currency, duplicates removed and bots left out. Refunds adds up the events named refund and the negative amounts of other events, as positive amounts and on the refund's date; Gross revenue adds up the other amounts; Net revenue is gross revenue minus refunds. Amounts are converted into the website's reporting currency at the European Central Bank's euro reference rate of each event's date, or of the last earlier date with rates, up to 7 days back, and rounded to the currency's minor unit. Amounts without such a rate are left out and counted in the totals per original currency, which are exact. With filters, an event with revenue counts only if it matches them. Revenue figures are analytics, not accounting records. | Goals page (revenue goals), Reports → Conversions |

### Why "Visitors" and not "Unique visitors"

A visitor can only be recognised within a single day, because the salt changes every day. Counting "unique visitors" over a whole month would need a stable identifier, which is exactly what Open Metrics avoids. So Visitors adds up each day's unique visitors. This is an honest number, and it is higher than a cookie-based "monthly unique visitors" figure for the same traffic.

Here is an example. Alice visits on Monday, Tuesday and Wednesday, and Bob visits only on Tuesday. For Monday to Wednesday the daily unique visitors are 1, 2 and 1, so Visitors is **4** and Average daily visitors is 4 ÷ 3 ≈ **1.3**.

## Known limitations

Visitor counts are estimates. These effects are known and accepted:

| Effect | Direction | Cause |
| --- | --- | --- |
| The same person on two different days counts as two visitors. | Over-count across days | The salt changes daily, by design. |
| Several people behind one IP with the same browser version count as one. | Under-count | Shared networks such as offices, schools and carrier NAT. |
| One person whose IP changes during the day counts as two. | Over-count | Mobile networks, switching VPNs on or off. |
| One person using two browsers or devices counts as two. | Over-count | No cross-device identification, by design. |
| A visit across midnight splits in two if the service restarted just before or after midnight. | Over-count of visits, rare | The midnight carry-over is kept in memory only. |

Visits are affected in the same way. Pageviews and Custom events are not affected. They count events, not people.

## Testing

Every metric on this page has a golden-dataset test: a fixed set of events with expected results counted by hand ([tools/golden](../tools/golden/README.md), ARCHITECTURE.md section 16). If you change a definition, change the dataset, this page and section 6.4 in the same pull request.

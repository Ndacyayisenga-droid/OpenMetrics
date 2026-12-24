# Phase 2 validation: usefulness of reports

- **Status:** Prepared; **not yet conducted**. The usage counters run in production from this change on; no interview has been held and no findings from users are recorded below yet.
- **Issue:** [#107](https://github.com/Ndacyayisenga-droid/OpenMetrics/issues/107)
- **Reference:** [ARCHITECTURE.md](../ARCHITECTURE.md), section 14.1 (Phase 2: usefulness of reports)
- **Material:** the interview guide below; the [notes template](interview-notes-template.md); the Grafana dashboard *Usage* ([operations.md](../operations.md#monitoring)); the rules in [README.md](README.md)
- **Needs:** early-access sites with real traffic (the Phase 1 recruiting in [phase-1.md](phase-1.md), issues.md entry 47), backups before inviting them (entry 48), and participants.

## Questions to answer

| # | Question | Decision it informs |
| --- | --- | --- |
| Q1 | Which reports, breakdowns, filters, ranges and comparisons do early-access users actually use, and which do they never open? | Phase 2 priorities: what to improve, what to leave alone |
| Q2 | Do the reports answer the questions website owners bring to them? Where do they leave the product (export, another tool) to get an answer? | Phase 2 priorities; the report builder's scope (the *Custom* tab) |
| Q3 | Do users understand the numbers they see (visitors, visits, bounce rate, conversions, revenue) without the glossary, and do they trust them? | Glossary, labels, methods page |
| Q4 | Are the reports fast enough on their sites? | Performance work (issues.md entries 65 and 66) |

## 1. Usage review (Q1, Q4)

The backend counts the Stats API requests it answers ([`StatsUsage`](../../services/backend/src/main/java/com/openmetrics/stats/StatsUsage.java)). It records only names from fixed lists: never a site, a user, a date or a filter's value. A name outside the lists is counted as `other`.

| Counter | Tags | What it tells |
| --- | --- | --- |
| `openmetrics_stats_requests_total` | `report` (the endpoint: `aggregate`, `timeseries`, `breakdown`, `events`, `pages`, `realtime`, `live`, `conversions`, `revenue`, `funnels`), `dimension` (breakdowns), `range`, `compare` | Which pages are opened (Dashboard and Reports call `aggregate`, `timeseries` and `breakdown`; Live calls `live`; *Visitors now* on the Dashboard and Live calls `realtime`, also on refresh; Funnels calls `funnels`), which breakdowns are loaded, which ranges and comparisons are chosen |
| `openmetrics_stats_filters_total` | `field` (the filter's dimension) | Which dimensions people filter on |

**How to read it:** open Grafana → *Open Metrics* → *Usage* at https://grafana.open-metrics.com and set the time range to the weeks under review. Prometheus keeps 15 days, so note the tables at least every two weeks during the review, in the table below. The same numbers in Prometheus (from a terminal in the `prometheus` container):

```promql
sort_desc(sum by (report) (round(increase(openmetrics_stats_requests_total[14d]))))
sort_desc(sum by (dimension) (round(increase(openmetrics_stats_requests_total{report="breakdown"}[14d]))))
sort_desc(sum by (field) (round(increase(openmetrics_stats_filters_total[14d]))))
sort_desc(sum by (range, compare) (round(increase(openmetrics_stats_requests_total[14d]))))
```

**What the counters cannot show** (say so when reporting them):

- They count API requests, not page views or people. One Reports page load requests every tab's data at once, so the counters do not tell which Reports tab was looked at; the interviews must.
- The defaults (`30d`, compared with the previous period) are counted like a choice. Read the other values against them.
- Our own visits to the dashboard are counted too. Note when the team used production during a review period.
- Speed comes from the *Queries* dashboard (p95 duration per endpoint), not from these counters.

| Period | Requests by report | Breakdowns by dimension | Filters by field | Ranges and comparisons | Sites active | Notes |
| --- | --- | --- | --- | --- | --- | --- |
| — | — | Not yet conducted | — | — | — | — |

## 2. Interviews (Q2, Q3)

Target: **5–8 owners of early-access sites** after they have had their data for at least **4 weeks**, so they have come back to the reports on their own. 30–45 minutes each, by video call with screen sharing, on their own site's data. Take notes with the [notes template](interview-notes-template.md); the rules in [README.md](README.md) apply (codes, no names, consent before recording).

**Guide:**

1. **Their questions (5 min).** What do you want to know about your website? When did you last open Open Metrics, and why? Ask for the last real occasion, not a typical one.
2. **Show me (15 min).** Ask them to answer that last question with Open Metrics while sharing their screen, thinking aloud. Do not help. Note where they go, which filters and ranges they set, where they hesitate and whether they reach an answer.
3. **Reading the numbers (10 min).** On their own Overview: what do Visitors, Visits and Bounce rate mean here? Is the number what you expected? If they use goals or revenue: what counts as a conversion? Compare their answers with the glossary.
4. **Gaps (5 min).** Is there a question the reports could not answer? What did you do instead (export, spreadsheet, another tool)? Which report have you never opened, and why?
5. **Custom reports (5 min).** If you could build one report yourself, what would be on it? Note the dimensions, metrics and grouping asked for, as input for the report builder's scope.
6. **Close.** Anything we did not ask? May we contact you again for the next phase?

| Code | Role (anonymised) | Site type and size | Weeks of data | Reports used (seen in the session) | Question answered alone | Date |
| --- | --- | --- | --- | --- | --- | --- |
| — | — | Not yet conducted | — | — | — | — |

## Pass marks

- At least 4 of 5 interviewees (or all of 3) answer their own last question with the reports without help.
- Every report and filter used by fewer than 1 in 5 active sites over the review period gets a decision: improve, hide, or keep as is with a reason.
- Every misunderstood metric gets a glossary or label change, or a follow-up issue.
- Every gap named by 2 or more interviewees gets a follow-up issue, labelled for the report builder if it is a custom report.
- No stats endpoint has a p95 over 1 second on the *Queries* dashboard for an early-access site; a slower one gets a follow-up issue.

## Known before the interviews

From the Phase 2 work itself, to check against what users say:

| Finding | Source | Follow-up |
| --- | --- | --- |
| Reports → Engagement's pages time out for sites with about 10 million events a month; their totals take 1.4–1.5 s | Query budget benchmark (#105) | issues.md entry 66 |
| The query budgets do not cover funnels, goals, filters or comparisons | #105 | issues.md entry 65 |
| Reports → Overview repeats the Dashboard; the export menu downloads the traffic whichever tab is open; no custom reports yet | #104 | issues.md entry 64 |
| The counters cannot tell which Reports tab is viewed, and dashboard visits are not recorded (weekly active sites, section 14.2) | This document | issues.md entries 47 and 68 |

## Participants

Anonymised; no names, emails, company names or site addresses (see [README.md](README.md)).

| Code | Activity | Role (anonymised) | Date |
| --- | --- | --- | --- |
| — | — | Not yet conducted | — |

## Findings

To be written after the review and the interviews, per question Q1–Q4. Say how many participants or sites each finding comes from, separate what people did (the counters, the screen sharing) from what they said, and include contradicting evidence.

## Decisions

| Finding | Decision informed | Outcome | Recorded in (issue, ADR, section) |
| --- | --- | --- | --- |
| — | Phase 2 priorities | Pending usage review and interviews | — |
| — | Report builder scope | Pending interviews | — |

## Limitations

To be filled in: the number of sites and interviewees, how they were recruited, the sites' types and sizes, and how many weeks of usage the review covers. Early-access users are likely more motivated than later users, and the counters include the team's own use.

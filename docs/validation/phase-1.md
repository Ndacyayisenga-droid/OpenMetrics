# Phase 1 validation: observed installs, side-by-side comparison, early access

- **Status:** Prepared; **not yet conducted**. No findings are recorded below yet.
- **Issue:** [#85](https://github.com/Ndacyayisenga-droid/OpenMetrics/issues/85)
- **Reference:** [ARCHITECTURE.md](../ARCHITECTURE.md), sections 14.1 and 14.2
- **Material:** [observation guide](phase-1-install-guide.md); the activation query [`db/runbooks/activation-measures.sql`](../../db/runbooks/activation-measures.sql); the rules in [README.md](README.md)
- **Needs:** a public deployment (issues.md, entry 28), the legal assessment for anything beyond observed test installs (#84, docs/legal/privacy-assessment.md), and participants.

## Questions to answer

| # | Question | Decision it informs |
| --- | --- | --- |
| Q1 | Can a developer who did not build the tracker go from sign-up to a first accepted event without help? How long does it take, and where do they get stuck? | Tracker API, installation guide, onboarding |
| Q2 | Do our numbers agree with an established tool on the same sites, and can every difference be explained by the documented method? | Glossary, privacy page, "Visitors" labels |
| Q3 | Do early-access sites activate, keep sending events and come back to the dashboard? | Onboarding, Phase 2 priorities |

## 1. Observed installs (Q1)

Target: **3–5 developers** who have not seen the code, the architecture document or a demo. Each installs the tracker on a site they control (their own, or a test page), on the production deployment, while sharing their screen. Run each session with the [observation guide](phase-1-install-guide.md).

**Measured per session:**
- **Time to first event:** from opening the sign-in page to the onboarding page confirming the first event. Note the time to site creation separately, so the installation itself can be read apart from sign-up.
- **Completion:** yes, yes with help, or no. "Help" is anything the observer said or showed beyond the opening task.
- **Problems:** each one with where it happened (page, step, document), what the developer expected, and how long it cost.
- **Setup:** framework or site type (plain HTML, Next.js, WordPress, …) and whether they used the snippet or the npm package.

| Code | Developer (anonymised) | Site type | Install method | Time to site | Time to first event | Completed | Help needed | Date |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| — | — | Not yet conducted | — | — | — | — | — | — |

**Pass mark:**
- at least 4 of 5 developers (or all of 3) complete without help;
- the median time to first event is under 10 minutes;
- every problem that cost more than a minute gets a follow-up issue.

## 2. Side-by-side comparison (Q2)

Target: **2–3 volunteer sites** that already use an established tool, for example Plausible, Matomo or Google Analytics. Open Metrics runs next to it for **at least 14 days**, then both are compared for the same dates and the same timezone.

| Measure | Compare with | Differences the method explains (docs/metrics.md, docs/privacy) |
| --- | --- | --- |
| Page views | Page views | Bots left out on both sides by different lists; ad blockers that block one script and not the other; single-page app navigation if the other tool counts it differently |
| Visitors (sum of daily visitors) | The other tool's visitors per day, summed | Our visitor is one browser on one IP address per day: several people behind one address count once; one person on two networks counts twice. Tools with cookies recognise a visitor across days, which makes their monthly figure lower |
| Average daily visitors | The other tool's daily visitors, averaged | As above |
| Top pages, referrers, countries, devices, browsers | The same reports | Query strings removed (ours); referrer and channel rules; the country database |

Record per site the totals and the difference in per cent, then explain each difference larger than 5 % with one of the documented causes. A difference no documented cause explains is a finding: a bug or a gap in the glossary.

| Site (anonymised) | Other tool | Dates | Page views (theirs / ours / Δ) | Daily visitors summed (theirs / ours / Δ) | Explained by |
| --- | --- | --- | --- | --- | --- |
| — | — | Not yet conducted | — | — | — |

The volunteer site owners decide whether running both tools needs their visitors' consent or a privacy notice update. The privacy page and the legal assessment help them with that, but they must not be told it needs neither.

## 3. Early-access sites (Q3)

Target: **10 sites** in Phase 1, recruited from the Phase 0 interviewees who agreed to be contacted, the volunteers above and the developer communities of the Phase 0 recruiting plan ([phase-0.md](phase-0.md)). Each site owner gets the installation guide and a contact for questions; nothing else.

The activation measures of section 14.2 come from the production database:

```sh
psql "$DATABASE_URL" -v from=2027-01-01 -v to=2027-04-01 -f db/runbooks/activation-measures.sql
```

| Measure (section 14.2) | Source | Value | Sites counted | Date |
| --- | --- | --- | --- | --- |
| Activation rate | `activation-measures.sql` | — | — | — |
| Time to first event (median, 90th percentile) | `activation-measures.sql` | — | — | — |
| Installation success | `activation-measures.sql` | — | — | — |
| Retention after 4 and 12 weeks | `activation-measures.sql` | — | — | — |
| Ingestion reliability (503 rate, duplicate rate, rejections by reason) | The alerts and `/actuator/metrics` ([operations.md](../operations.md)); the usage ledger | — | — | — |
| Weekly active sites | Needs dashboard visits, which are not recorded yet | Not available | — | — |
| Feedback | Support topics and conversations, by code | — | — | — |

## Participants

Anonymised; no names, emails, company names or site addresses (see [README.md](README.md)).

| Code | Activity | Role (anonymised) | Date |
| --- | --- | --- | --- |
| — | — | Not yet conducted | — |

## Findings

To be written after the activities, per question Q1–Q3. Say how many participants each finding comes from, separate what people did from what they said, and include contradicting evidence.

## Decisions

| Finding | Decision informed | Outcome | Recorded in (issue, ADR, section) |
| --- | --- | --- | --- |
| — | Tracker API, docs, onboarding | Pending observed installs | — |
| — | Glossary, methods page | Pending comparison | — |

## Limitations

To be filled in: sample size, how participants were recruited, which site types were covered, and what the comparison cannot show. For example, two tools on one site share the same ad-blocking visitors, so any absolute undercount is invisible to the comparison.

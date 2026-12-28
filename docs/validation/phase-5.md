# Phase 5 validation: pricing and early-access conversion

- **Status:** Prepared, **not yet conducted**. No interviews have been held and there are no paying organizations
  yet, so the conversion tables below are empty. The draft price list of [ADR 022](../adr/022-plans-limits-and-prices.md)
  is what interviewees react to.
- **Issue:** [#404](https://github.com/Ndacyayisenga-droid/OpenMetrics/issues/404), which depends on #382 (plans,
  limits and prices).
- **Reference:** [ARCHITECTURE.md](../ARCHITECTURE.md), section 14.1 (Phase 5: pricing and willingness to pay).
- **Material:** the interview guide below, the [notes template](interview-notes-template.md), the conversion query
  [`db/runbooks/conversion-measures.sql`](../../db/runbooks/conversion-measures.sql), and the rules in
  [README.md](README.md).
- **Needs:** early-access organizations with a few weeks of real use, a draft price list from #382, the Stripe
  account (issues.md, entry 97) and approved terms (entry 109) before anyone can pay.

## Questions to answer

| # | Question | Decision it informs |
| --- | --- | --- |
| Q1 | Which limit do customers think in: events a month, sites, members or features? Which one would make them upgrade? | The plans' allowances (#382) |
| Q2 | Which price is too cheap to trust, acceptable, expensive but possible, and too expensive, for the plan that fits them? | The prices in Stripe and on the website |
| Q3 | Is a free tier needed to try Open Metrics, or is a trial enough? How long a trial? | Free tier and trial length |
| Q4 | How many early-access organizations start paying when asked to, and how many leave? | Whether the plans work; changes before a wider launch |

## 1. Interviews (Q1–Q3)

Target: **8–12 conversations**: at least 5 owners or admins of early-access organizations, and 3 or more prospects
who use another analytics tool today. Each takes 30 minutes by video call. Take notes with the
[notes template](interview-notes-template.md). The rules in [README.md](README.md) apply: participant codes, no names
or company names, and consent before recording. Do not show the draft prices before step 4, so the answers are not
anchored on them.

**Guide:**

1. **Today (5 min).** What do you use for analytics now, and what does it cost you, in money and in time? Who decides
   on tools like this, and who pays? Ask about their last real purchase of a tool, not a typical one.
2. **Their usage (5 min).** How many sites, events a month (for early-access users, look it up together on the Billing
   page) and people need access? Which features would they miss first?
3. **The limit (5 min).** "If a plan had one limit, which would feel fair: events, sites or members?" Then ask what
   they would do on reaching it: upgrade, reduce tracking, or leave.
4. **Price (10 min).** Show the plan that fits their usage, without its price. For that plan, ask: at what monthly
   price would it be so cheap that you would doubt it? At what price is it a bargain? At what price does it start to
   feel expensive, though you would still consider it? At what price is it too expensive to consider? Then show the
   draft price and ask for their reaction, and whether monthly or yearly billing suits them.
5. **Trying it (3 min).** Would you need a free plan to try it, or is a trial enough? How long a trial?
6. **Close (2 min).** Ask early-access users: if early access ended next month at this price, would you pay, move to
   the free tier, or leave? May we contact you again?

| Code | Role (anonymised) | Current tool and cost | Sites / events a month / members | Limit that feels fair | Too cheap / bargain / expensive / too expensive (EUR a month) | Free tier or trial | Would pay at the draft price | Date |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| — | — | Not yet conducted | — | — | — | — | — | — |

## 2. Conversion (Q4)

Conversion is measured from the database with
[`db/runbooks/conversion-measures.sql`](../../db/runbooks/conversion-measures.sql). The cohort is the organizations
whose early access started in a period. For each cohort the query counts how many started checkout, started a trial,
pay now (their Stripe subscription is `active` or `past_due`), moved to another plan (with the median number of days
until then), and cancelled. It reads only, and it shows counts, never organizations. The test
`ConversionMeasuresIntegrationTests` runs it with psql.

```sh
psql "$DATABASE_URL" -v from=2027-01-01 -v to=2027-04-01 -f db/runbooks/conversion-measures.sql
```

Run it on production (from the `postgres` container, or through an SSH tunnel) once paid plans start. Repeat it
monthly for each cohort, and when early access ends for a cohort. Record the results below. A cohort's conversion is
read at least 30 days after its organizations were asked to choose a plan, because trials and decisions take time.

**What the query cannot show** (say so when reporting it):

- It does not know who was asked to pay. Record the date and the offer sent to each cohort in the table.
- "Paying now" is the state Stripe last reported. A failed payment shows as `past_due` until dunning ends.
- Deleted organizations are not counted, so organizations that left by deleting their account are missing. The
  number that left is the cohort size noted when it was asked, minus the cohort now.
- Test organizations and our own organizations count too. Note them.

| Cohort (early access started) | Asked to choose a plan on, with the offer | Cohort size then / now | Started checkout | Started a trial | Paying now | Conversion rate | Moved to another plan (median days) | Cancelled | Read on |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| — | — | — | — | — | — | Not yet measured | — | — | — |

## Pass marks

- The final price list is recorded below, with the interview answers each price rests on, before prices are set in
  Stripe and on the website.
- Every limit or price that 3 or more interviewees found unfair or too expensive gets a decision: change it, or keep
  it with a reason.
- Conversion is measured for the first cohort 30 days after it was asked, and the result is recorded in the table.
  If fewer than 1 in 5 active early-access organizations pay, the plans are reviewed before a wider launch.

## Price list and decisions

| Plan | Allowances | Monthly price | Yearly price | Rests on | Decided on |
| --- | --- | --- | --- | --- | --- |
| Free | 10,000 events a month (1,000 in other environments), 2 members, 2 API keys, 1 shared link per site | €0 | — | ADR 022 draft; no interviews yet | Draft, 2026-12-29 |
| Starter | 100,000 events (10,000), 5 members, 5 API keys, 10 shared links | €12 | €120 (planned) | ADR 022 draft; no interviews yet | Draft, 2026-12-29 |
| Team | 1,000,000 events (100,000), 20 members, 20 API keys, 50 shared links, require 2FA | €49 | €490 (planned) | ADR 022 draft; no interviews yet | Draft, 2026-12-29 |
| Business | 5,000,000 events (500,000), unlimited members and shared links, 50 API keys, require 2FA | €149 | €1,490 (planned) | ADR 022 draft; no interviews yet | Draft, 2026-12-29 |

| Finding | Decision it informs | What changed and where |
| --- | --- | --- |
| — | — | Not yet conducted |
